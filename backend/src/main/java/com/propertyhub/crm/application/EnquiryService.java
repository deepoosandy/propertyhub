package com.propertyhub.crm.application;

import com.propertyhub.crm.api.EnquiryCreated;
import com.propertyhub.crm.domain.CrmErrors;
import com.propertyhub.crm.domain.Enquiry;
import com.propertyhub.crm.domain.EnquiryChannel;
import com.propertyhub.crm.domain.EnquiryRepository;
import com.propertyhub.crm.domain.EnquirySource;
import com.propertyhub.crm.domain.Lead;
import com.propertyhub.crm.domain.LeadActivity;
import com.propertyhub.crm.domain.LeadActivityRepository;
import com.propertyhub.crm.domain.LeadRepository;
import com.propertyhub.identity.api.IdentityApi;
import com.propertyhub.identity.api.UserContact;
import com.propertyhub.listing.api.EnquiryTarget;
import com.propertyhub.listing.api.ListingLookupApi;
import com.propertyhub.listing.api.ListingSummaryViews.PropertySummaryView;
import com.propertyhub.notification.api.NotificationApi;
import com.propertyhub.notification.api.NotificationRequest;
import com.propertyhub.notification.api.NotificationTarget;
import com.propertyhub.notification.api.NotificationTemplates;
import com.propertyhub.shared.security.RateLimitRule;
import com.propertyhub.shared.security.RateLimiter;
import com.propertyhub.shared.web.BadRequestException;
import com.propertyhub.shared.web.NotFoundException;
import com.propertyhub.shared.web.PageResponse;
import com.propertyhub.shared.web.TooManyRequestsException;
import com.propertyhub.shared.web.UnauthorizedException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Enquiries and the enquiry → lead upsert (REQ-003, architecture.md §3.4).
 *
 * <p>Concurrency: the write runs in READ COMMITTED. The poster's live lead for the buyer phone is
 * row-locked before the 24 h rule is checked, so enquiries joining one lead are serialised and each
 * sees the others' committed rows. When two first enquiries race, the second lead insert hits
 * uk_leads_owner_active_phone; the whole write is retried and then joins (and locks) the new lead.
 */
@Service
public class EnquiryService {

  private static final Logger log = LoggerFactory.getLogger(EnquiryService.class);
  private static final int MAX_WRITE_ATTEMPTS = 3;

  /** Payload {@code buyerName} when a signed-out buyer gave no name. */
  static final String UNNAMED_BUYER = "A buyer";

  private final EnquiryRepository enquiries;
  private final LeadRepository leads;
  private final LeadActivityRepository activities;
  private final ListingLookupApi listings;
  private final IdentityApi identity;
  private final NotificationApi notifications;
  private final RateLimiter rateLimiter;
  private final CrmProperties properties;
  private final ApplicationEventPublisher events;
  private final TransactionTemplate writeTx;
  private final Clock clock;

  public EnquiryService(
      EnquiryRepository enquiries,
      LeadRepository leads,
      LeadActivityRepository activities,
      ListingLookupApi listings,
      IdentityApi identity,
      NotificationApi notifications,
      RateLimiter rateLimiter,
      CrmProperties properties,
      ApplicationEventPublisher events,
      PlatformTransactionManager transactionManager,
      Clock clock) {
    this.enquiries = enquiries;
    this.leads = leads;
    this.activities = activities;
    this.listings = listings;
    this.identity = identity;
    this.notifications = notifications;
    this.rateLimiter = rateLimiter;
    this.properties = properties;
    this.events = events;
    this.writeTx = new TransactionTemplate(transactionManager);
    this.writeTx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
    this.clock = clock;
  }

  /** The buyer behind an enquiry; {@code userId} null when they have no account. */
  private record Buyer(Long userId, String name, String phone, String email) {}

  /**
   * Creates an enquiry on an ACTIVE listing and upserts the poster's lead.
   *
   * @param callerPublicId signed-in buyer, or null for an anonymous buyer (OTP required)
   */
  public EnquiryView create(
      String callerPublicId, String propertyPublicId, EnquiryCommand command, String ip) {
    check(
        "enquiry:ip:" + (ip == null || ip.isBlank() ? "unknown" : ip),
        properties.rateLimit().enquiryPerIp());
    EnquiryTarget target =
        listings
            .findActiveForEnquiry(propertyPublicId)
            .orElseThrow(
                () -> new NotFoundException(CrmErrors.LISTING_NOT_FOUND, "Listing not found"));
    UserContact poster = identity.findContact(target.posterUserId()).orElse(null);

    Buyer buyer =
        callerPublicId != null
            ? signedInBuyer(callerPublicId, command)
            : anonymousBuyer(command, target, ip);
    if (Objects.equals(buyer.userId(), target.posterUserId())
        || (poster != null && buyer.phone().equals(poster.phone()))) {
      throw new BadRequestException(
          CrmErrors.OWN_LISTING_ENQUIRY, "You cannot enquire about your own listing");
    }

    Written written = write(target, poster, buyer, command);
    PropertySummaryView summary = listings.findSummaries(List.of(target.id())).get(target.id());
    log.info(
        "event=enquiry_created enquiryId={} propertyId={} newLead={} anonymous={}",
        written.enquiry().getPublicId(),
        target.publicId(),
        written.newLead(),
        callerPublicId == null);
    return view(written.enquiry(), summary, false, null);
  }

  /** Enquiries on the caller's listings (owner inbox), newest first, with the buyer's phone. */
  @Transactional(readOnly = true)
  public PageResponse<EnquiryView> received(String callerPublicId, int page, int size) {
    Long userId = activeUserId(callerPublicId);
    return page(enquiries.findByPosterUserId(userId, newestFirst(page, size)), true);
  }

  /** Enquiries the caller sent while signed in (or anonymously from their account's phone). */
  @Transactional(readOnly = true)
  public PageResponse<EnquiryView> sent(String callerPublicId, int page, int size) {
    Long userId = activeUserId(callerPublicId);
    return page(enquiries.findByBuyerUserId(userId, newestFirst(page, size)), false);
  }

  // ------------------------------------------------------------------ write

  private record Written(Enquiry enquiry, boolean newLead) {}

  private Written write(
      EnquiryTarget target, UserContact poster, Buyer buyer, EnquiryCommand command) {
    for (int attempt = 1; ; attempt++) {
      try {
        return writeTx.execute(status -> writeOnce(target, poster, buyer, command));
      } catch (DataIntegrityViolationException | ConcurrencyFailureException e) {
        if (attempt >= MAX_WRITE_ATTEMPTS) {
          throw e;
        }
        log.info(
            "event=enquiry_write_retry propertyId={} attempt={} cause={}",
            target.publicId(),
            attempt,
            e.getClass().getSimpleName());
      }
    }
  }

  private Written writeOnce(
      EnquiryTarget target, UserContact poster, Buyer buyer, EnquiryCommand command) {
    Instant now = clock.instant();
    Lead lead = leads.findLiveForUpdate(target.posterUserId(), buyer.phone()).orElse(null);
    rejectIfTooSoon(target.id(), buyer.phone(), now);

    boolean newLead = lead == null;
    if (newLead) {
      lead =
          leads.saveAndFlush(
              Lead.fromEnquiry(
                  target.posterUserId(),
                  target.cityId(),
                  buyer.name(),
                  buyer.phone(),
                  buyer.email(),
                  now));
    }
    lead.recordEnquiry(buyer.name(), buyer.email(), target.id(), now);

    EnquiryChannel channel = command.channel() == null ? EnquiryChannel.FORM : command.channel();
    Enquiry enquiry =
        enquiries.save(
            Enquiry.create(
                new Enquiry.Details(
                    target.id(),
                    target.cityId(),
                    target.posterUserId(),
                    buyer.userId(),
                    buyer.name(),
                    buyer.phone(),
                    buyer.email(),
                    trimToNull(command.message()),
                    channel,
                    EnquirySource.WEB),
                lead.getId(),
                now));
    activities.save(
        LeadActivity.enquiry(
            lead.getId(),
            buyer.userId(),
            enquiry.getMessage(),
            enquiry.getPublicId(),
            target.publicId(),
            now));
    listings.recordEnquiry(target.id());
    notify(target, poster, buyer, lead, enquiry);
    events.publishEvent(
        new EnquiryCreated(
            enquiry.getId(),
            enquiry.getPublicId(),
            target.id(),
            target.publicId(),
            target.cityId(),
            target.posterUserId(),
            buyer.userId(),
            lead.getId(),
            newLead,
            now));
    return new Written(enquiry, newLead);
  }

  /**
   * REQ-004 rule 2, written to the outbox in the enquiry's transaction: the poster gets an SMS and
   * an in-app item linking to their lead; the buyer an SMS confirmation and, with an account, an
   * in-app item linking to the enquiry. The payload never carries the buyer's phone.
   */
  private void notify(
      EnquiryTarget target, UserContact poster, Buyer buyer, Lead lead, Enquiry enquiry) {
    Map<String, String> payload =
        Map.of(
            "buyerName",
            buyer.name() != null ? buyer.name() : UNNAMED_BUYER,
            "propertyTitle",
            target.title());
    if (poster != null && poster.phone() != null) {
      notifications.enqueue(
          NotificationRequest.sms(
              target.posterUserId(),
              poster.phone(),
              NotificationTemplates.ENQUIRY_RECEIVED,
              payload));
    }
    notifications.enqueue(
        NotificationRequest.inApp(
            target.posterUserId(),
            NotificationTemplates.ENQUIRY_RECEIVED,
            payload,
            null,
            NotificationTarget.lead(lead.getPublicId())));
    notifications.enqueue(
        NotificationRequest.sms(
            buyer.userId(), buyer.phone(), NotificationTemplates.ENQUIRY_CONFIRMATION, payload));
    if (buyer.userId() != null) {
      notifications.enqueue(
          NotificationRequest.inApp(
              buyer.userId(),
              NotificationTemplates.ENQUIRY_CONFIRMATION,
              payload,
              null,
              NotificationTarget.enquiry(enquiry.getPublicId())));
    }
  }

  /** 24 h rule (REQ-003): same phone + listing at most once per window. */
  private void rejectIfTooSoon(Long propertyId, String phone, Instant now) {
    Duration window = properties.enquiryRepeatWindow();
    Instant latest = enquiries.findLatestSince(propertyId, phone, now.minus(window));
    if (latest != null) {
      throw new TooManyRequestsException(
          CrmErrors.ENQUIRY_TOO_SOON,
          "You already enquired about this listing recently",
          Duration.between(now, latest.plus(window)).toSeconds());
    }
  }

  // ------------------------------------------------------------------ buyers

  private Buyer signedInBuyer(String callerPublicId, EnquiryCommand command) {
    UserContact me =
        identity
            .findActiveContact(callerPublicId)
            .orElseThrow(
                () -> new UnauthorizedException("UNAUTHORIZED", "Authentication required"));
    if (me.phone() == null) {
      throw new BadRequestException(
          CrmErrors.PHONE_REQUIRED, "Add a phone number to your profile first");
    }
    if (!me.phoneVerified()) {
      throw new BadRequestException(
          CrmErrors.PHONE_NOT_VERIFIED, "Verify your phone number before sending an enquiry");
    }
    check("enquiry:phone:" + me.phone(), properties.rateLimit().enquiryPerPhone());
    String name = trimToNull(command.name());
    return new Buyer(me.id(), name != null ? name : me.fullName(), me.phone(), me.email());
  }

  /**
   * Phone ownership is proven by an ENQUIRY OTP, verified (and consumed) by identity. The
   * own-listing check runs only after the OTP (in {@link #create}), so it cannot be used to probe
   * which phone posted a listing.
   */
  private Buyer anonymousBuyer(EnquiryCommand command, EnquiryTarget target, String ip) {
    if (isBlank(command.phone())
        || isBlank(command.otpChallengeId())
        || isBlank(command.otpCode())) {
      throw new BadRequestException(
          CrmErrors.OTP_REQUIRED, "phone, otpChallengeId and otpCode are required when signed out");
    }
    String phone =
        identity
            .normalizePhone(command.phone())
            .orElseThrow(() ->
                new BadRequestException(CrmErrors.INVALID_PHONE, "Phone number is not valid"));
    check("enquiry:phone:" + phone, properties.rateLimit().enquiryPerPhone());
    // No 24 h check before the OTP: answering ENQUIRY_TOO_SOON to an unproven caller would reveal
    // whether this phone recently enquired about the listing. A blocked buyer therefore uses up
    // the OTP; the locked check in writeOnce decides.
    String verified =
        identity.verifyEnquiryOtp(command.otpChallengeId(), command.otpCode(), phone, ip);
    Long userId = identity.findActiveUserIdByPhone(verified).orElse(null);
    return new Buyer(userId, trimToNull(command.name()), verified, null);
  }

  // ------------------------------------------------------------------ reads

  private Long activeUserId(String callerPublicId) {
    return identity
        .findActiveUserId(callerPublicId)
        .orElseThrow(() -> new UnauthorizedException("UNAUTHORIZED", "Authentication required"));
  }

  private static Pageable newestFirst(int page, int size) {
    return PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "createdAt", "id"));
  }

  private PageResponse<EnquiryView> page(Page<Enquiry> result, boolean forPoster) {
    Map<Long, PropertySummaryView> summaries =
        listings.findSummaries(
            result.getContent().stream().map(Enquiry::getPropertyId).distinct().toList());
    Map<Long, String> leadIds = new HashMap<>();
    List<Long> ids = result.getContent().stream().map(Enquiry::getLeadId).distinct().toList();
    if (forPoster && !ids.isEmpty()) {
      leads.findRefs(ids).forEach(r -> leadIds.put((Long) r[0], (String) r[1]));
    }
    Function<Enquiry, EnquiryView> mapper =
        e -> view(e, summaries.get(e.getPropertyId()), forPoster, leadIds.get(e.getLeadId()));
    return PageResponse.of(result, mapper);
  }

  /** Contract {@code Enquiry}; poster views carry the buyer phone and the lead's public id. */
  static EnquiryView view(
      Enquiry e, PropertySummaryView property, boolean forPoster, String leadPublicId) {
    return new EnquiryView(
        e.getPublicId(),
        property,
        e.getBuyerName(),
        forPoster ? e.getBuyerPhone() : null,
        e.getMessage(),
        e.getChannel().name(),
        e.getCreatedAt(),
        forPoster ? leadPublicId : null);
  }

  private void check(String key, RateLimitRule rule) {
    RateLimiter.Decision decision = rateLimiter.tryAcquire(key, rule);
    if (!decision.allowed()) {
      throw new TooManyRequestsException(
          CrmErrors.RATE_LIMITED, "Too many requests, retry later", decision.retryAfterSeconds());
    }
  }

  private static boolean isBlank(String s) {
    return s == null || s.isBlank();
  }

  private static String trimToNull(String s) {
    return isBlank(s) ? null : s.strip();
  }
}

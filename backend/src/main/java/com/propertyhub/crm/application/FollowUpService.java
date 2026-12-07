package com.propertyhub.crm.application;

import com.propertyhub.crm.application.CrmViews.FollowUpView;
import com.propertyhub.crm.domain.ActivityType;
import com.propertyhub.crm.domain.CrmErrors;
import com.propertyhub.crm.domain.FollowUp;
import com.propertyhub.crm.domain.FollowUpRepository;
import com.propertyhub.crm.domain.FollowUpStatus;
import com.propertyhub.crm.domain.Lead;
import com.propertyhub.crm.domain.LeadRepository;
import com.propertyhub.identity.api.IdentityApi;
import com.propertyhub.identity.api.UserContact;
import com.propertyhub.notification.api.NotificationApi;
import com.propertyhub.notification.api.NotificationRequest;
import com.propertyhub.notification.api.NotificationTarget;
import com.propertyhub.notification.api.NotificationTemplates;
import com.propertyhub.shared.web.BadRequestException;
import com.propertyhub.shared.web.ConflictException;
import com.propertyhub.shared.web.NotFoundException;
import com.propertyhub.subscription.api.EntitlementApi;
import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Follow-ups (REQ-003) and their reminders (REQ-004 r3, REQ-005): each open follow-up has one
 * FOLLOW_UP_DUE in-app item (plus an SMS on plans with smsReminders) scheduled at its due time
 * (target FOLLOW_UP), moved or withdrawn with it. {@code leads.next_follow_up_at} is kept at the
 * earliest open follow-up.
 */
@Service
public class FollowUpService {

  /** What a PATCH does; exactly one per request. */
  public enum Action {
    COMPLETE,
    CANCEL,
    RESCHEDULE,
    EDIT_NOTE
  }

  private final FollowUpRepository followUps;
  private final LeadRepository leads;
  private final CrmSupport support;
  private final NotificationApi notifications;
  private final EntitlementApi entitlements;
  private final IdentityApi identity;
  private final Clock clock;

  public FollowUpService(
      FollowUpRepository followUps,
      LeadRepository leads,
      CrmSupport support,
      NotificationApi notifications,
      EntitlementApi entitlements,
      IdentityApi identity,
      Clock clock) {
    this.followUps = followUps;
    this.leads = leads;
    this.support = support;
    this.notifications = notifications;
    this.entitlements = entitlements;
    this.identity = identity;
    this.clock = clock;
  }

  @Transactional
  public FollowUpView create(long brokerId, String leadPublicId, Instant dueAt, String note) {
    Instant now = clock.instant();
    requireFuture(dueAt, now);
    Lead lead = support.liveLead(brokerId, leadPublicId);
    FollowUp followUp =
        followUps.save(new FollowUp(lead.getId(), brokerId, dueAt, trimToNull(note)));
    remind(lead, followUp);
    support.log(
        lead,
        brokerId,
        ActivityType.FOLLOW_UP,
        followUp.getNote(),
        meta(followUp, "SCHEDULED"),
        now);
    afterChange(lead, now);
    return CrmAssembler.followUp(followUp, CrmAssembler.ref(lead));
  }

  /**
   * DONE (note = outcome), CANCELLED, reschedule ({@code dueAt}, optional new note) or a note-only
   * edit. Only PENDING follow-ups change (409 FOLLOW_UP_CLOSED).
   */
  @Transactional
  public FollowUpView update(
      long brokerId, String followUpPublicId, FollowUpStatus status, Instant dueAt, String note) {
    Action action = action(status, dueAt, note);
    FollowUp followUp =
        followUps
            .findByPublicIdAndOwnerUserId(followUpPublicId, brokerId)
            .orElseThrow(
                () -> new NotFoundException(CrmErrors.FOLLOW_UP_NOT_FOUND, "Follow-up not found"));
    if (!followUp.isOpen()) {
      throw new ConflictException(CrmErrors.FOLLOW_UP_CLOSED, "This follow-up is already closed");
    }
    Lead lead = support.lockedLead(followUp.getLeadId());
    Instant now = clock.instant();
    NotificationTarget target = target(followUp);
    String text = trimToNull(note);
    // Entity changes first and flushed; the outbox (bulk delete + insert) comes last, so nothing
    // here relies on entities staying managed across the notification statements.
    boolean remindAgain;
    switch (action) {
      case COMPLETE -> {
        followUp.complete(text, now);
        support.log(lead, brokerId, ActivityType.FOLLOW_UP, text, meta(followUp, "DONE"), now);
        remindAgain = false;
      }
      case CANCEL -> {
        followUp.cancel(now);
        support.log(lead, brokerId, ActivityType.FOLLOW_UP, text, meta(followUp, "CANCELLED"), now);
        remindAgain = false;
      }
      case RESCHEDULE -> {
        requireFuture(dueAt, now);
        followUp.reschedule(dueAt);
        if (text != null) {
          followUp.setNote(text);
        }
        support.log(
            lead,
            brokerId,
            ActivityType.FOLLOW_UP,
            followUp.getNote(),
            meta(followUp, "RESCHEDULED"),
            now);
        remindAgain = true;
      }
      case EDIT_NOTE -> {
        followUp.setNote(text);
        remindAgain = followUp.getDueAt().isAfter(now);
      }
      default -> throw new IllegalStateException(action.name());
    }
    followUps.saveAndFlush(followUp);
    if (action != Action.EDIT_NOTE || remindAgain) {
      notifications.cancelUpcoming(target);
    }
    if (remindAgain) {
      remind(lead, followUp);
    }
    afterChange(lead, now);
    return CrmAssembler.followUp(followUp, CrmAssembler.ref(lead));
  }

  static Action action(FollowUpStatus status, Instant dueAt, String note) {
    if (status != null && dueAt != null) {
      throw new BadRequestException(
          CrmErrors.INVALID_UPDATE, "Send either status or dueAt, not both");
    }
    if (status == FollowUpStatus.DONE) {
      return Action.COMPLETE;
    }
    if (status == FollowUpStatus.CANCELLED) {
      return Action.CANCEL;
    }
    if (status != null) {
      throw new BadRequestException(CrmErrors.INVALID_UPDATE, "status must be DONE or CANCELLED");
    }
    if (dueAt != null) {
      return Action.RESCHEDULE;
    }
    if (note != null) {
      return Action.EDIT_NOTE;
    }
    throw new BadRequestException(CrmErrors.INVALID_UPDATE, "Nothing to update");
  }

  /**
   * FOLLOW_UP_DUE to the broker at the due time: always in-app; also by SMS when the broker's plan
   * has smsReminders (REQ-005). The plan is read when the reminder is (re)scheduled.
   */
  private void remind(Lead lead, FollowUp followUp) {
    String name = lead.getContactName() != null ? lead.getContactName() : lead.getContactPhone();
    long ownerId = followUp.getOwnerUserId();
    Map<String, String> payload =
        Map.of("leadName", name, "note", followUp.getNote() == null ? "" : followUp.getNote());
    notifications.enqueue(
        NotificationRequest.inApp(
            ownerId,
            NotificationTemplates.FOLLOW_UP_DUE,
            payload,
            followUp.getDueAt(),
            target(followUp)));
    if (entitlements.effectivePlan(ownerId).smsReminders()) {
      identity
          .findContact(ownerId)
          .map(UserContact::phone)
          .ifPresent(phone ->
              notifications.enqueue(
                  NotificationRequest.sms(
                      ownerId,
                      phone,
                      NotificationTemplates.FOLLOW_UP_DUE,
                      payload,
                      followUp.getDueAt(),
                      target(followUp))));
    }
  }

  private void afterChange(Lead lead, Instant now) {
    followUps.flush();
    leads.syncNextFollowUp(lead.getId());
    support.touch(lead, now);
  }

  private static NotificationTarget target(FollowUp followUp) {
    return new NotificationTarget(NotificationTarget.Type.FOLLOW_UP, followUp.getPublicId());
  }

  private static Map<String, Object> meta(FollowUp followUp, String action) {
    Map<String, Object> m = new LinkedHashMap<>();
    m.put("followUpId", followUp.getPublicId());
    m.put("action", action);
    m.put("dueAt", followUp.getDueAt().toString());
    return m;
  }

  private static void requireFuture(Instant at, Instant now) {
    if (!at.isAfter(now)) {
      throw new BadRequestException(CrmErrors.TIME_IN_PAST, "Pick a time in the future");
    }
  }

  private static String trimToNull(String s) {
    return s == null || s.isBlank() ? null : s.strip();
  }
}

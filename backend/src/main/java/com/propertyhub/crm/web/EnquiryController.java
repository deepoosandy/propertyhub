package com.propertyhub.crm.web;

import com.propertyhub.crm.application.EnquiryService;
import com.propertyhub.crm.application.EnquiryView;
import com.propertyhub.shared.security.CurrentUser;
import com.propertyhub.shared.web.ApiPaths;
import com.propertyhub.shared.web.PageResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Enquiries (REQ-003): create on a listing, owner inbox, buyer history. */
@RestController
public class EnquiryController {

  private static final String ULID = "^[0-9A-HJKMNP-TV-Z]{26}$";

  private final EnquiryService enquiries;

  public EnquiryController(EnquiryService enquiries) {
    this.enquiries = enquiries;
  }

  /** Public; an optional bearer token identifies a signed-in buyer. */
  @PostMapping(ApiPaths.BASE + "/properties/{publicId}/enquiries")
  @ResponseStatus(HttpStatus.CREATED)
  public EnquiryView create(
      @PathVariable @Pattern(regexp = ULID) String publicId,
      @Valid @RequestBody EnquiryBody body,
      Authentication authentication,
      HttpServletRequest request) {
    String caller =
        authentication instanceof JwtAuthenticationToken jwt && jwt.isAuthenticated()
            ? jwt.getToken().getSubject()
            : null;
    return enquiries.create(caller, publicId, body.toCommand(), request.getRemoteAddr());
  }

  @GetMapping(ApiPaths.BASE + "/me/enquiries/received")
  public PageResponse<EnquiryView> received(
      CurrentUser user,
      @RequestParam(defaultValue = "0") @Min(0) int page,
      @RequestParam(defaultValue = "" + PageResponse.DEFAULT_SIZE)
          @Min(1)
          @Max(PageResponse.MAX_SIZE)
          int size) {
    return enquiries.received(user.publicId(), page, size);
  }

  @GetMapping(ApiPaths.BASE + "/me/enquiries/sent")
  public PageResponse<EnquiryView> sent(
      CurrentUser user,
      @RequestParam(defaultValue = "0") @Min(0) int page,
      @RequestParam(defaultValue = "" + PageResponse.DEFAULT_SIZE)
          @Min(1)
          @Max(PageResponse.MAX_SIZE)
          int size) {
    return enquiries.sent(user.publicId(), page, size);
  }
}

package com.propertyhub.listing.web;

import com.propertyhub.listing.api.ListingSummaryViews.PropertySummaryView;
import com.propertyhub.listing.application.ShortlistService;
import com.propertyhub.shared.security.CurrentUser;
import com.propertyhub.shared.web.ApiPaths;
import com.propertyhub.shared.web.PageResponse;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** The caller's shortlist (authenticated). */
@RestController
public class ShortlistController {

  private static final String ULID = "^[0-9A-HJKMNP-TV-Z]{26}$";
  private static final String SHORTLIST = ApiPaths.BASE + "/me/shortlist";

  private final ShortlistService shortlists;

  public ShortlistController(ShortlistService shortlists) {
    this.shortlists = shortlists;
  }

  @GetMapping(SHORTLIST)
  public PageResponse<PropertySummaryView> list(
      CurrentUser user,
      @RequestParam(defaultValue = "0") @Min(0) int page,
      @RequestParam(defaultValue = "" + PageResponse.DEFAULT_SIZE)
          @Min(1)
          @Max(PageResponse.MAX_SIZE)
          int size) {
    return shortlists.list(user.publicId(), page, size);
  }

  @PutMapping(SHORTLIST + "/{publicId}")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void add(CurrentUser user, @PathVariable @Pattern(regexp = ULID) String publicId) {
    shortlists.add(user.publicId(), publicId);
  }

  @DeleteMapping(SHORTLIST + "/{publicId}")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void remove(CurrentUser user, @PathVariable @Pattern(regexp = ULID) String publicId) {
    shortlists.remove(user.publicId(), publicId);
  }
}

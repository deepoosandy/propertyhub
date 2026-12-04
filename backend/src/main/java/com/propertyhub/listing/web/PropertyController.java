package com.propertyhub.listing.web;

import com.propertyhub.listing.application.ListingService;
import com.propertyhub.listing.application.ListingViews.PropertyDetailView;
import com.propertyhub.listing.application.ListingViews.PropertySummaryView;
import com.propertyhub.listing.application.PropertyInput;
import com.propertyhub.listing.domain.PropertyStatus;
import com.propertyhub.shared.security.CurrentUser;
import com.propertyhub.shared.web.ApiPaths;
import com.propertyhub.shared.web.PageResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Poster listing endpoints (REQ-002). Search is a separate feature (T-009). */
@RestController
public class PropertyController {

  private static final String ULID = "^[0-9A-HJKMNP-TV-Z]{26}$";
  private static final String PROPERTY = ApiPaths.BASE + "/properties/{publicId}";

  private final ListingService listings;

  public PropertyController(ListingService listings) {
    this.listings = listings;
  }

  @PostMapping(ApiPaths.BASE + "/properties")
  @ResponseStatus(HttpStatus.CREATED)
  public PropertyDetailView create(CurrentUser user, @Valid @RequestBody PropertyInput body) {
    return listings.create(user.publicId(), body);
  }

  /** Public for ACTIVE listings; the optional bearer token identifies poster/moderators. */
  @GetMapping(PROPERTY)
  public PropertyDetailView get(
      @PathVariable @Pattern(regexp = ULID) String publicId, Authentication authentication) {
    if (authentication instanceof JwtAuthenticationToken jwt && jwt.isAuthenticated()) {
      Set<String> roles =
          jwt.getAuthorities().stream()
              .map(GrantedAuthority::getAuthority)
              .filter(a -> a.startsWith("ROLE_"))
              .map(a -> a.substring("ROLE_".length()))
              .collect(Collectors.toUnmodifiableSet());
      return listings.get(jwt.getToken().getSubject(), roles, publicId);
    }
    return listings.get(null, Set.of(), publicId);
  }

  @PutMapping(PROPERTY)
  public PropertyDetailView update(
      CurrentUser user,
      @PathVariable @Pattern(regexp = ULID) String publicId,
      @Valid @RequestBody PropertyInput body) {
    return listings.update(user.publicId(), publicId, body);
  }

  @DeleteMapping(PROPERTY)
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void delete(CurrentUser user, @PathVariable @Pattern(regexp = ULID) String publicId) {
    listings.delete(user.publicId(), publicId);
  }

  @PostMapping(PROPERTY + "/submit")
  public PropertyDetailView submit(
      CurrentUser user, @PathVariable @Pattern(regexp = ULID) String publicId) {
    return listings.submit(user.publicId(), publicId);
  }

  @PostMapping(PROPERTY + "/status")
  public PropertyDetailView changeStatus(
      CurrentUser user,
      @PathVariable @Pattern(regexp = ULID) String publicId,
      @Valid @RequestBody StatusChangeBody body) {
    return listings.changeStatus(user.publicId(), publicId, body.action());
  }

  @PutMapping(PROPERTY + "/media")
  public PropertyDetailView replacePhotos(
      CurrentUser user,
      @PathVariable @Pattern(regexp = ULID) String publicId,
      @Valid @RequestBody PhotosBody body) {
    return listings.replacePhotos(user.publicId(), publicId, body.items());
  }

  @GetMapping(ApiPaths.BASE + "/me/properties")
  public PageResponse<PropertySummaryView> myListings(
      CurrentUser user,
      @RequestParam(required = false) PropertyStatus status,
      @RequestParam(defaultValue = "0") @Min(0) int page,
      @RequestParam(defaultValue = "" + PageResponse.DEFAULT_SIZE)
          @Min(1)
          @Max(PageResponse.MAX_SIZE)
          int size) {
    return listings.myListings(user.publicId(), status, page, size);
  }
}

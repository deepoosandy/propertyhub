package com.propertyhub.location.web;

import com.propertyhub.location.application.AdminCityView;
import com.propertyhub.location.application.AdminLocalityView;
import com.propertyhub.location.application.LocationAdminService;
import com.propertyhub.shared.security.CurrentUser;
import com.propertyhub.shared.web.ApiPaths;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** ADMIN-only city and locality management. */
@RestController
@RequestMapping(ApiPaths.BASE + "/admin/cities")
public class LocationAdminController {

  private final LocationAdminService admin;

  public LocationAdminController(LocationAdminService admin) {
    this.admin = admin;
  }

  @GetMapping
  public List<AdminCityView> cities(CurrentUser caller) {
    return admin.listCities(caller);
  }

  // No @Size on PATCH path variables: mixing it with @Valid body switches Spring to method
  // validation, whose shared error mapping reports field "body" instead of "active".
  // Over-long slugs simply 404.
  @PatchMapping("/{citySlug}")
  public AdminCityView toggleCity(
      CurrentUser caller,
      @PathVariable String citySlug,
      @Valid @RequestBody ActiveToggleBody body) {
    return admin.setCityActive(caller, citySlug, body.active());
  }

  @GetMapping("/{citySlug}/localities")
  public List<AdminLocalityView> localities(
      CurrentUser caller, @PathVariable @Size(max = 100) String citySlug) {
    return admin.listLocalities(caller, citySlug);
  }

  @PatchMapping("/{citySlug}/localities/{localitySlug}")
  public AdminLocalityView toggleLocality(
      CurrentUser caller,
      @PathVariable String citySlug,
      @PathVariable String localitySlug,
      @Valid @RequestBody ActiveToggleBody body) {
    return admin.setLocalityActive(caller, citySlug, localitySlug, body.active());
  }
}

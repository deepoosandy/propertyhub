package com.propertyhub.location.web;

import com.propertyhub.location.application.CityView;
import com.propertyhub.location.application.LocalityView;
import com.propertyhub.location.application.LocationService;
import com.propertyhub.shared.web.ApiPaths;
import jakarta.validation.constraints.Size;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping(ApiPaths.BASE + "/cities")
public class LocationController {

  private final LocationService locations;

  public LocationController(LocationService locations) {
    this.locations = locations;
  }

  @GetMapping
  public List<CityView> cities() {
    return locations.listActiveCities();
  }

  @GetMapping("/{citySlug}/localities")
  public List<LocalityView> localities(
      @PathVariable @Size(max = 100) String citySlug,
      @RequestParam(required = false) @Size(min = 1, max = 100) String q) {
    return locations.listLocalities(citySlug, q);
  }
}

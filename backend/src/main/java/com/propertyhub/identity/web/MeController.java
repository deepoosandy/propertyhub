package com.propertyhub.identity.web;

import com.propertyhub.identity.application.BrokerProfileCommand;
import com.propertyhub.identity.application.BrokerProfileView;
import com.propertyhub.identity.application.ProfileService;
import com.propertyhub.identity.application.UpdateProfileCommand;
import com.propertyhub.identity.application.UserProfileView;
import com.propertyhub.shared.security.CurrentUser;
import com.propertyhub.shared.web.ApiPaths;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** The caller's own account; any authenticated role. */
@RestController
@RequestMapping(ApiPaths.BASE + "/me")
public class MeController {

  private final ProfileService profiles;

  public MeController(ProfileService profiles) {
    this.profiles = profiles;
  }

  @GetMapping
  public UserProfileView me(CurrentUser user) {
    return profiles.getProfile(user.publicId());
  }

  @PatchMapping
  public UserProfileView update(CurrentUser user, @Valid @RequestBody UpdateProfileBody body) {
    return profiles.updateProfile(
        user.publicId(),
        new UpdateProfileCommand(
            body.fullName(),
            body.email(),
            body.preferredCity(),
            body.preferredLanguage(),
            body.avatarMediaId()));
  }

  @PutMapping("/broker-profile")
  public BrokerProfileView saveBrokerProfile(
      CurrentUser user, @Valid @RequestBody BrokerProfileBody body) {
    return profiles.saveBrokerProfile(
        user.publicId(),
        new BrokerProfileCommand(
            body.agencyName(),
            body.reraNumber(),
            body.officeAddress(),
            body.operatingCities(),
            body.yearsExperience(),
            body.bio()));
  }
}

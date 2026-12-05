package com.propertyhub.notification.application;

import static org.assertj.core.api.Assertions.assertThat;

import com.propertyhub.notification.application.NotificationProperties.Template;
import com.propertyhub.notification.application.NotificationTemplateCatalog.Rendered;
import java.util.Map;
import org.junit.jupiter.api.Test;

class NotificationTemplateCatalogTest {

  private final NotificationTemplateCatalog catalog =
      new NotificationTemplateCatalog(
          new NotificationProperties(
              Map.of(
                  "ENQUIRY_RECEIVED",
                  new Template("New enquiry", "{buyerName} asked about {propertyTitle}", "")),
              null,
              null));

  @Test
  void fillsPlaceholdersFromPayload() {
    Rendered text =
        catalog.render(
            "ENQUIRY_RECEIVED", Map.of("buyerName", "Asha", "propertyTitle", "2 BHK, Gomti Nagar"));
    assertThat(text).isEqualTo(new Rendered("New enquiry", "Asha asked about 2 BHK, Gomti Nagar"));
  }

  @Test
  void missingKeysRenderEmptyAndSpecialCharactersAreLiteral() {
    assertThat(catalog.render("ENQUIRY_RECEIVED", Map.of("propertyTitle", "Plot $1 \\ {x}")).body())
        .isEqualTo(" asked about Plot $1 \\ {x}");
  }

  @Test
  void unknownTemplateFallsBackToItsCode() {
    assertThat(catalog.render("REMOVED", Map.of())).isEqualTo(new Rendered("REMOVED", ""));
    assertThat(catalog.find("REMOVED")).isEmpty();
    assertThat(catalog.find("ENQUIRY_RECEIVED")).isPresent();
  }

  @Test
  void nullPatternRendersEmpty() {
    assertThat(NotificationTemplateCatalog.fill(null, Map.of())).isEmpty();
  }
}

package com.propertyhub.notification.application;

import com.propertyhub.notification.application.NotificationProperties.Template;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/**
 * Template catalogue from {@code app.notification.templates}. In-app text is rendered when read, so
 * a wording change applies to stored items too. {@code {key}} placeholders take payload values;
 * missing keys render as empty text.
 */
@Component
public class NotificationTemplateCatalog {

  private static final Pattern PLACEHOLDER = Pattern.compile("\\{([A-Za-z0-9_]+)}");

  private final Map<String, Template> templates;

  public NotificationTemplateCatalog(NotificationProperties props) {
    this.templates = props.templates();
  }

  public Optional<Template> find(String code) {
    return Optional.ofNullable(templates.get(code));
  }

  /** In-app title and body; a template removed from config falls back to its code. */
  public Rendered render(String code, Map<String, String> payload) {
    Template template = templates.get(code);
    if (template == null) {
      return new Rendered(code, "");
    }
    return new Rendered(
        fill(template.title(), payload).stripTrailing(),
        fill(template.body(), payload).stripTrailing());
  }

  static String fill(String pattern, Map<String, String> payload) {
    if (pattern == null) {
      return "";
    }
    Matcher m = PLACEHOLDER.matcher(pattern);
    StringBuilder out = new StringBuilder();
    while (m.find()) {
      m.appendReplacement(out, Matcher.quoteReplacement(payload.getOrDefault(m.group(1), "")));
    }
    m.appendTail(out);
    return out.toString();
  }

  public record Rendered(String title, String body) {}
}

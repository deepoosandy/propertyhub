package com.propertyhub.moderation.web;

import com.propertyhub.moderation.application.DecisionCommand;
import com.propertyhub.moderation.domain.ModerationActionType;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** Contract {@code ModerationDecision}. */
public record ModerationDecisionBody(
    @NotNull ModerationActionType action,
    @Size(max = 50) String reasonCode,
    @Size(max = 1000) String note,
    @Min(0) Integer version) {

  DecisionCommand toCommand() {
    return new DecisionCommand(action, reasonCode, note, version);
  }
}

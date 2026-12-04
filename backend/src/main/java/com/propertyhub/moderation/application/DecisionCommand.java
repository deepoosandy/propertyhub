package com.propertyhub.moderation.application;

import com.propertyhub.moderation.domain.ModerationActionType;

/**
 * A moderator decision ({@code ModerationDecision} in the contract). {@code version}: optional
 * expected listing version (ignored for broker profiles).
 */
public record DecisionCommand(
    ModerationActionType action, String reasonCode, String note, Integer version) {}

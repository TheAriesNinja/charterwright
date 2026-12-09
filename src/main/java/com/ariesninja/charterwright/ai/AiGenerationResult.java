package com.ariesninja.charterwright.ai;

import com.ariesninja.charterwright.api.BlueprintDefinition;

import javax.annotation.Nullable;
import java.util.Objects;

/**
 * Immutable outcome of an asynchronous AI blueprint generation request.
 */
public record AiGenerationResult(
        boolean success,
        @Nullable BlueprintDefinition blueprint,
        @Nullable SemanticBuildingPlan plan,
        @Nullable String errorMessage
) {
    public static AiGenerationResult ok(BlueprintDefinition blueprint, SemanticBuildingPlan plan) {
        Objects.requireNonNull(blueprint, "blueprint");
        Objects.requireNonNull(plan, "plan");
        return new AiGenerationResult(true, blueprint, plan, null);
    }

    public static AiGenerationResult failure(String errorMessage) {
        return failure(errorMessage, null);
    }

    public static AiGenerationResult failure(@Nullable String errorMessage, @Nullable AiProviderConfig config) {
        String safeMessage = (errorMessage == null || errorMessage.isBlank())
                ? "AI blueprint generation failed."
                : errorMessage;
        if (config != null) {
            safeMessage = config.redactSecret(safeMessage);
        }
        return new AiGenerationResult(false, null, null, safeMessage);
    }
}

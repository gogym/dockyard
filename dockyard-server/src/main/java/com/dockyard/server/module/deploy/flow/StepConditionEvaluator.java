package com.dockyard.server.module.deploy.flow;

import com.dockyard.server.module.deploy.step.StepContext;
import com.dockyard.server.module.deploy.step.StepVariableResolver;

/**
 * Step condition evaluator: the condition expression first goes through variable substitution
 * (reusing the safety checks of {@link StepVariableResolver}), then is judged with simple
 * operators; no script engine is introduced to avoid injection risk. Supported forms:
 * <ul>
 *   <li>empty / null → always true</li>
 *   <li>{@code A == B} / {@code A != B} (both sides expand variables, trim, then compare exactly)</li>
 *   <li>{@code contains(A, B)} (A contains B after expansion)</li>
 *   <li>any other non-empty expression → true when non-blank after variable expansion</li>
 * </ul>
 */
public final class StepConditionEvaluator {

    private StepConditionEvaluator() {
    }

    /**
     * Whether the condition matches (expression evaluation errors count as not matching,
     * without interrupting the pipeline)
     */
    public static boolean matches(String condition, StepContext ctx) {
        if (condition == null || condition.isBlank()) {
            return true;
        }
        String expr = condition.trim();
        try {
            if (expr.startsWith("contains(") && expr.endsWith(")")) {
                String[] args = splitArgs(expr.substring("contains(".length(), expr.length() - 1));
                if (args.length == 2) {
                    return resolve(args[0], ctx).contains(resolve(args[1], ctx));
                }
                return false;
            }
            int ne = expr.indexOf("!=");
            if (ne > 0) {
                return !resolve(expr.substring(0, ne), ctx).equals(resolve(expr.substring(ne + 2), ctx));
            }
            int eq = expr.indexOf("==");
            if (eq > 0) {
                return resolve(expr.substring(0, eq), ctx).equals(resolve(expr.substring(eq + 2), ctx));
            }
            return !resolve(expr, ctx).isBlank();
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * Substitute variables and trim
     */
    private static String resolve(String raw, StepContext ctx) {
        return StepVariableResolver.resolve(raw, ctx).trim();
    }

    /**
     * Top-level comma split (contains takes exactly two args, no nested handling needed)
     */
    private static String[] splitArgs(String raw) {
        int idx = raw.indexOf(',');
        if (idx < 0) {
            return new String[]{raw};
        }
        return new String[]{raw.substring(0, idx), raw.substring(idx + 1)};
    }
}

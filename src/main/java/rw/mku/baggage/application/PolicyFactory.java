package rw.mku.baggage.application;

import rw.mku.baggage.domain.policy.ConnectionRiskSearchPriorityPolicy;
import rw.mku.baggage.domain.policy.DeliveryRoutingPolicy;
import rw.mku.baggage.domain.policy.ExceptionalReleaseVerificationPolicy;
import rw.mku.baggage.domain.policy.LeastLoadedRoutingPolicy;
import rw.mku.baggage.domain.policy.NearestCourierRoutingPolicy;
import rw.mku.baggage.domain.policy.ReleaseVerificationPolicy;
import rw.mku.baggage.domain.policy.SearchPriorityPolicy;
import rw.mku.baggage.domain.policy.StandardReleaseVerificationPolicy;
import rw.mku.baggage.domain.policy.StandardSearchPriorityPolicy;
import rw.mku.baggage.infrastructure.config.AppConfig;

import java.util.Locale;
import java.util.logging.Logger;

/**
 * Factory that turns configuration names into policy instances.
 *
 * <p>This is the single place that knows which concrete strategies exist. Services receive a
 * policy through their constructor and never name an implementation, so swapping the station's
 * release rules is a one-line configuration change and a test can inject its own strategy
 * without touching the factory at all.</p>
 *
 * <p>An unknown name is a start-up failure rather than a silent fallback. Quietly defaulting to
 * the permissive release policy because someone mistyped a setting is precisely the kind of
 * "safe" behaviour that releases the wrong bag.</p>
 */
public final class PolicyFactory {

    private static final Logger LOG = Logger.getLogger(PolicyFactory.class.getName());

    private PolicyFactory() {
    }

    public static SearchPriorityPolicy searchPriorityPolicy(AppConfig config) {
        String name = config.get("search.priority.policy", "connection-risk").toLowerCase(Locale.ROOT);
        SearchPriorityPolicy policy = switch (name) {
            case "standard-ageing", "standard" -> new StandardSearchPriorityPolicy();
            case "connection-risk", "connection" -> new ConnectionRiskSearchPriorityPolicy();
            default -> throw new AppConfig.ConfigurationException(
                    "Unknown search.priority.policy '%s'. Use standard-ageing or connection-risk."
                            .formatted(name));
        };
        LOG.config(() -> "Search priority policy: " + policy.name());
        return policy;
    }

    public static ReleaseVerificationPolicy releasePolicy(AppConfig config) {
        String name = config.get("release.policy", "supervisor-override").toLowerCase(Locale.ROOT);
        ReleaseVerificationPolicy policy = switch (name) {
            case "standard-two-of-three", "standard" -> new StandardReleaseVerificationPolicy();
            case "supervisor-override", "exceptional" -> new ExceptionalReleaseVerificationPolicy();
            default -> throw new AppConfig.ConfigurationException(
                    "Unknown release.policy '%s'. Use standard-two-of-three or supervisor-override."
                            .formatted(name));
        };
        LOG.config(() -> "Release verification policy: " + policy.name());
        return policy;
    }

    public static DeliveryRoutingPolicy deliveryRoutingPolicy(AppConfig config) {
        String name = config.get("delivery.routing.policy", "nearest-first").toLowerCase(Locale.ROOT);
        DeliveryRoutingPolicy policy = switch (name) {
            case "nearest-first", "nearest" -> new NearestCourierRoutingPolicy();
            case "least-loaded", "balanced" -> new LeastLoadedRoutingPolicy();
            default -> throw new AppConfig.ConfigurationException(
                    "Unknown delivery.routing.policy '%s'. Use nearest-first or least-loaded."
                            .formatted(name));
        };
        LOG.config(() -> "Delivery routing policy: " + policy.name());
        return policy;
    }
}

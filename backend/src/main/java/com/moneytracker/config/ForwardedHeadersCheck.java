package com.moneytracker.config;

import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.cloud.CloudPlatform;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.web.server.autoconfigure.ServerProperties.ForwardHeadersStrategy;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

/**
 * Refuses to start with a proxy setting that would quietly break the rate limits, which count
 * clients by address (RateLimitFilter):
 * <ul>
 *   <li>FORWARD_HEADERS=framework (Spring's ForwardedHeaderFilter) takes X-Forwarded-For from any
 *       client, so anyone could pick the address they are counted under. native takes it only
 *       from TRUSTED_PROXIES.</li>
 *   <li>Tomcat reads TRUSTED_PROXIES as CIDR ranges only when the value has a '/'. Anything else is
 *       a regular expression, so "10.0.0.5, 10.0.0.6" or "fd00::5" matches no proxy at all, and
 *       every client would count as the proxy. (A malformed range stops Tomcat itself.)</li>
 * </ul>
 */
@Component
@ConditionalOnWebApplication
public class ForwardedHeadersCheck {

    ForwardedHeadersCheck(Environment env) {
        String problem = problem(strategy(env), env.getProperty("server.tomcat.remoteip.internal-proxies"));
        if (problem != null) throw new IllegalStateException(problem);
    }

    /**
     * The strategy as Spring applies it. Binding forgives case, quotes and punctuation ("\"native\""
     * and "Native" are NATIVE, as they are for the server), and with none set a cloud platform that
     * uses forward headers turns native on, as it does for Tomcat.
     */
    static ForwardHeadersStrategy strategy(Environment env) {
        ForwardHeadersStrategy set =
            Binder.get(env).bind("server.forward-headers-strategy", ForwardHeadersStrategy.class).orElse(null);
        if (set != null) return set;
        CloudPlatform platform = CloudPlatform.getActive(env);
        return platform != null && platform.isUsingForwardHeaders() ? ForwardHeadersStrategy.NATIVE : null;
    }

    /** What is wrong with the strategy and the trusted proxies, or null when nothing is. */
    static String problem(ForwardHeadersStrategy strategy, String trustedProxies) {
        if (strategy == ForwardHeadersStrategy.FRAMEWORK) {
            return "FORWARD_HEADERS=framework would take X-Forwarded-For from any client. "
                + "Use FORWARD_HEADERS=native, which trusts it only from TRUSTED_PROXIES.";
        }
        if (strategy != ForwardHeadersStrategy.NATIVE) return null;
        String proxies = trustedProxies == null ? "" : trustedProxies.trim();
        if (proxies.isEmpty()) {
            return "FORWARD_HEADERS=native needs TRUSTED_PROXIES: the proxy's address as a CIDR range, such as 127.0.0.1/32.";
        }
        for (String entry : proxies.split(",", -1)) {
            String range = entry.trim();
            if (range.indexOf('/') <= 0) {
                return "TRUSTED_PROXIES takes comma-separated CIDR ranges such as 10.0.0.5/32 or fd00::5/128, not \""
                    + range + "\".";
            }
        }
        return null;
    }
}

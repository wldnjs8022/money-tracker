package com.moneytracker.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.boot.web.server.autoconfigure.ServerProperties.ForwardHeadersStrategy.FRAMEWORK;
import static org.springframework.boot.web.server.autoconfigure.ServerProperties.ForwardHeadersStrategy.NATIVE;
import static org.springframework.boot.web.server.autoconfigure.ServerProperties.ForwardHeadersStrategy.NONE;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

class ForwardedHeadersCheckTest {

    private static final String STRATEGY = "server.forward-headers-strategy";
    private static final String PROXIES = "server.tomcat.remoteip.internal-proxies";

    @Test
    void withoutForwardingAnyProxyListIsFine() {
        assertThat(ForwardedHeadersCheck.problem(null, null)).isNull();
        assertThat(ForwardedHeadersCheck.problem(NONE, "garbage")).isNull();
        assertThat(ForwardedHeadersCheck.problem(NONE, "")).isNull();
    }

    @Test
    void nativeTakesCidrRangesOnly() {
        assertThat(ForwardedHeadersCheck.problem(NATIVE, "127.0.0.0/8, ::1/128")).isNull();
        assertThat(ForwardedHeadersCheck.problem(NATIVE, " 10.0.0.5/32 ,fd00::5/128 ")).isNull();
        // Tomcat would read these as a regular expression that matches no proxy.
        assertThat(ForwardedHeadersCheck.problem(NATIVE, "10.0.0.5, 10.0.0.6")).contains("\"10.0.0.5\"");
        assertThat(ForwardedHeadersCheck.problem(NATIVE, "fd00::5")).contains("CIDR");
        assertThat(ForwardedHeadersCheck.problem(NATIVE, "10.0.0.5/32, 10.0.0.6")).contains("\"10.0.0.6\"");
        assertThat(ForwardedHeadersCheck.problem(NATIVE, "10.0.0.5/32,")).contains("\"\"");
        assertThat(ForwardedHeadersCheck.problem(NATIVE, "/32")).isNotNull();
        assertThat(ForwardedHeadersCheck.problem(NATIVE, "")).contains("needs TRUSTED_PROXIES");
        assertThat(ForwardedHeadersCheck.problem(NATIVE, null)).contains("needs TRUSTED_PROXIES");
    }

    @Test
    void frameworkWouldTrustEveryClient() {
        assertThat(ForwardedHeadersCheck.problem(FRAMEWORK, "127.0.0.0/8")).contains("any client");
        assertThat(ForwardedHeadersCheck.problem(FRAMEWORK, null)).contains("any client");
    }

    @Test
    void theStrategyIsReadTheWaySpringBindsIt() {
        assertThat(ForwardedHeadersCheck.strategy(new MockEnvironment())).isNull();
        assertThat(ForwardedHeadersCheck.strategy(env("none"))).isEqualTo(NONE);
        // backend/.env is read as a .properties file, which keeps quotes; Spring still turns native on.
        for (String spelling : new String[] {"native", "NATIVE", " Native ", "\"native\"", "na-tive"}) {
            assertThat(ForwardedHeadersCheck.strategy(env(spelling))).as(spelling).isEqualTo(NATIVE);
        }
        assertThat(ForwardedHeadersCheck.strategy(env("\"framework\""))).isEqualTo(FRAMEWORK);
        // Unset on a cloud platform that uses forward headers, Tomcat's proxy valve is on.
        var kubernetes = new MockEnvironment().withProperty("spring.main.cloud-platform", "kubernetes");
        assertThat(ForwardedHeadersCheck.strategy(kubernetes)).isEqualTo(NATIVE);
        var none = new MockEnvironment().withProperty("spring.main.cloud-platform", "none");
        assertThat(ForwardedHeadersCheck.strategy(none)).isNull();
    }

    @Test
    void aQuotedStrategyIsCheckedLikeAPlainOne() {
        assertThatThrownBy(() -> new ForwardedHeadersCheck(env("\"native\"").withProperty(PROXIES, "10.0.0.5, 10.0.0.6")))
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContaining("\"10.0.0.5\"");
        assertThatThrownBy(() -> new ForwardedHeadersCheck(new MockEnvironment()
                .withProperty("spring.main.cloud-platform", "kubernetes")
                .withProperty(PROXIES, "10.0.0.5")))
            .isInstanceOf(IllegalStateException.class);
        assertThatCode(() -> new ForwardedHeadersCheck(env("\"native\"").withProperty(PROXIES, "127.0.0.0/8, ::1/128")))
            .doesNotThrowAnyException();
        assertThatCode(() -> new ForwardedHeadersCheck(env("none").withProperty(PROXIES, "garbage")))
            .doesNotThrowAnyException();
    }

    private static MockEnvironment env(String strategy) {
        return new MockEnvironment().withProperty(STRATEGY, strategy);
    }
}

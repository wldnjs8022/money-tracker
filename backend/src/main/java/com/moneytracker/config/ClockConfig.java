package com.moneytracker.config;

import com.moneytracker.common.Dates;
import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class ClockConfig {

    /** Injected wherever "today" matters, so tests can pin the date. */
    @Bean
    Clock clock() {
        return Clock.system(Dates.KST);
    }
}

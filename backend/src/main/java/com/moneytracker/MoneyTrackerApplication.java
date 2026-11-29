package com.moneytracker;

import java.time.ZoneOffset;
import java.util.TimeZone;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

@SpringBootApplication
@ConfigurationPropertiesScan
public class MoneyTrackerApplication {

    public static void main(String[] args) {
        // Timestamps are UTC end to end; this keeps `java -jar` the same as the Gradle tasks, which pass
        // -Duser.timezone=UTC. Calendar days never depend on it (Dates uses Korea time explicitly).
        TimeZone.setDefault(TimeZone.getTimeZone(ZoneOffset.UTC));
        SpringApplication.run(MoneyTrackerApplication.class, args);
    }
}

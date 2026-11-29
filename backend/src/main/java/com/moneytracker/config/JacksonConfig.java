package com.moneytracker.config;

import org.springframework.boot.jackson.autoconfigure.JsonFactoryBuilderCustomizer;
import org.springframework.boot.jackson.autoconfigure.JsonMapperBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.core.TokenStreamFactory;
import tools.jackson.databind.cfg.CoercionAction;
import tools.jackson.databind.cfg.CoercionInputShape;
import tools.jackson.databind.type.LogicalType;

/** How request bodies are read (size limits are in application.yml). */
@Configuration
public class JacksonConfig {

    /**
     * Whole numbers stay whole: a JSON 4500.7, "4500" or "" sent where the API takes an integer
     * (amounts, opening balances) is a 400 instead of being cut to 4500 or read as nothing.
     */
    @Bean
    JsonMapperBuilderCustomizer wholeNumbersOnly() {
        return builder -> builder.withCoercionConfig(LogicalType.Integer, config -> config
            .setCoercion(CoercionInputShape.Float, CoercionAction.Fail)
            .setCoercion(CoercionInputShape.String, CoercionAction.Fail)
            .setCoercion(CoercionInputShape.EmptyString, CoercionAction.Fail));
    }

    /**
     * Property names aren't pooled in Jackson's shared symbol table. One anonymous body full of
     * hash-colliding names could leave that table in a state where ordinary requests kept failing
     * to parse until a restart; request bodies here are tiny, so the pooling bought nothing.
     */
    @Bean
    JsonFactoryBuilderCustomizer noSharedNameTable() {
        return builder -> builder.disable(TokenStreamFactory.Feature.CANONICALIZE_PROPERTY_NAMES);
    }
}

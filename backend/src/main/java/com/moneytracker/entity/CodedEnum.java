package com.moneytracker.entity;

import jakarta.persistence.AttributeConverter;

/** An enum stored and sent as a lowercase code ("income", "new_place"). */
public interface CodedEnum {

    String value();

    static <E extends Enum<E> & CodedEnum> E fromValue(Class<E> type, String value) {
        if (value == null) return null;
        for (E e : type.getEnumConstants()) {
            if (e.value().equals(value)) return e;
        }
        return null;
    }

    /** JPA mapping for a CodedEnum column. */
    abstract class Converter<E extends Enum<E> & CodedEnum> implements AttributeConverter<E, String> {

        private final Class<E> type;

        protected Converter(Class<E> type) {
            this.type = type;
        }

        @Override
        public String convertToDatabaseColumn(E attribute) {
            return attribute == null ? null : attribute.value();
        }

        @Override
        public E convertToEntityAttribute(String dbData) {
            if (dbData == null) return null;
            E e = fromValue(type, dbData);
            if (e == null) throw new IllegalStateException("Unknown " + type.getSimpleName() + ": " + dbData);
            return e;
        }
    }
}

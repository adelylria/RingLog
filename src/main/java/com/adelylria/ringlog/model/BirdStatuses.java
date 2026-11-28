package com.adelylria.ringlog.model;

import java.io.IOException;
import java.io.StringWriter;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;

/** Lossless multi-selection stored in the existing, historically free-text status field. */
public final class BirdStatuses {

    public static final String ENCODED_PREFIX = "@ringlog-estados:";

    private static final JsonFactory JSON = new JsonFactory();

    private BirdStatuses() {
    }

    public static List<String> decode(String stored) {
        if (stored == null || stored.isBlank()) return List.of();
        if (stored.startsWith(ENCODED_PREFIX)) {
            List<String> decoded = decodeArray(stored.substring(ENCODED_PREFIX.length()));
            if (decoded != null) return decoded;
        }
        return List.of(normalize(stored));
    }

    public static String encode(Collection<String> selections) {
        LinkedHashSet<String> unique = new LinkedHashSet<>();
        if (selections != null) {
            for (String selection : selections) add(unique, selection);
        }
        List<String> values = List.copyOf(unique);
        if (values.isEmpty()) return null;
        if (values.size() == 1 && !values.get(0).startsWith(ENCODED_PREFIX)) return values.get(0);

        StringWriter output = new StringWriter();
        try (JsonGenerator json = JSON.createGenerator(output)) {
            json.writeStartArray();
            for (String value : values) json.writeString(value);
            json.writeEndArray();
        } catch (IOException exception) {
            throw new IllegalStateException("No se pudo guardar la selección de estados.", exception);
        }
        return ENCODED_PREFIX + output;
    }

    private static List<String> decodeArray(String encoded) {
        try (JsonParser json = JSON.createParser(encoded)) {
            if (json.nextToken() != JsonToken.START_ARRAY) return null;
            LinkedHashSet<String> values = new LinkedHashSet<>();
            for (JsonToken token = json.nextToken(); token != JsonToken.END_ARRAY; token = json.nextToken()) {
                if (token != JsonToken.VALUE_STRING) return null;
                add(values, json.getText());
            }
            if (json.nextToken() != null) return null;
            return List.copyOf(values);
        } catch (IOException exception) {
            // A malformed reserved-looking historical value remains one opaque status.
            return null;
        }
    }

    private static void add(LinkedHashSet<String> values, String value) {
        if (value != null && !value.isBlank()) values.add(normalize(value));
    }

    private static String normalize(String value) {
        return BirdStatusCatalog.find(value).map(BirdStatusCatalog.Entry::code).orElse(value);
    }
}

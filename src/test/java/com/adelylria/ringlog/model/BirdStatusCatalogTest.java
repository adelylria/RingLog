package com.adelylria.ringlog.model;

import java.util.HashSet;
import java.util.List;

public final class BirdStatusCatalogTest {

    private BirdStatusCatalogTest() {
    }

    public static void catalogContainsEveryOfficialCodeExactlyOnce() {
        List<String> expectedCodes = List.of(
                "B0", "B1",
                "F0", "F1", "F2", "F3", "F4", "F5", "F9",
                "E0", "E1", "E2", "E3", "E9",
                "L0", "L1", "L2", "L3", "L4", "L5", "L6", "L7", "L8", "L9",
                "G0", "G1", "G2", "G3", "G4", "G9",
                "V0", "V1", "V2", "V3", "V4", "V5", "V6", "V9",
                "X0", "X1", "X2", "X3", "X4", "X5", "X6", "X7", "X8", "X9"
        );
        List<String> actualCodes = BirdStatusCatalog.entries().stream()
                .map(BirdStatusCatalog.Entry::code)
                .toList();

        require(actualCodes.equals(expectedCodes),
                "The bird-status catalog must keep the official order and codes");
        require(new HashSet<>(actualCodes).size() == actualCodes.size(),
                "Bird-status codes must be unique");
    }

    public static void statusCanBeResolvedAndDisplayedByCode() {
        BirdStatusCatalog.Entry status = BirdStatusCatalog.find(" f5 ").orElseThrow();

        require("Lesiones previas y enfermedades".equals(status.category()),
                "A status must expose its category");
        require("Lesión en la pata causada por la anilla".equals(status.description()),
                "A status must expose its complete meaning");
        require(BirdStatusCatalog.display("F5").startsWith("F5 · "),
                "The readable status must retain its official code");
        require("CÓDIGO ANTIGUO".equals(BirdStatusCatalog.display("CÓDIGO ANTIGUO")),
                "Unknown historical status values must never be reinterpreted");
    }

    public static void multipleStatusesPreserveOrderAndNormalizeOnlyOfficialCodes() {
        List<String> selections = java.util.Arrays.asList(
                " f5 ", "B0", "F5", null, "", "  ", "Estado antiguo 🐦", "estado antiguo 🐦", "b0"
        );
        List<String> expected = List.of("F5", "B0", "Estado antiguo 🐦", "estado antiguo 🐦");
        String encoded = BirdStatuses.encode(selections);
        require(encoded.startsWith(BirdStatuses.ENCODED_PREFIX),
                "A multiple selection must carry its explicit storage marker");
        require(BirdStatuses.decode(encoded).equals(expected),
                "Official aliases must deduplicate in selection order without rewriting unknown legacy values");
        require("F5".equals(BirdStatuses.encode(List.of(" f5 ", "F5"))),
                "One normalized official selection must keep the simple legacy representation");
        require(BirdStatuses.encode(null) == null
                        && BirdStatuses.encode(java.util.Arrays.asList(null, "", "  ")) == null,
                "Clearing every selection must store NULL");
        require(BirdStatuses.decode(null).isEmpty() && BirdStatuses.decode(" \t\r\n").isEmpty(),
                "Unspecified historical statuses must decode as no selection");
    }

    public static void opaqueHistoricalStatusesAreNeverSplitOrReinterpreted() {
        for (String legacy : List.of(
                "F5, B0", "F5; B0", "F5 / B0", "[\"F5\",\"B0\"]", "  Estado antiguo  ",
                "Observación: café 中文 🐦 — dijo \"bien\"; ruta \\campo\nsegunda línea"
        )) {
            require(BirdStatuses.decode(legacy).equals(List.of(legacy)),
                    "Legacy punctuation and text must remain a single exact opaque value");
            require(legacy.equals(BirdStatuses.encode(List.of(legacy))),
                    "A single legacy value must preserve its existing representation");
        }
        String collision = BirdStatuses.ENCODED_PREFIX + "[\"F5\",\"B0\"]";
        String encoded = BirdStatuses.encode(List.of(collision));
        require(!collision.equals(encoded) && BirdStatuses.decode(encoded).equals(List.of(collision)),
                "A literal legacy value colliding with the marker must be escaped as a one-item array");
        List<String> unusual = List.of("F5", "Café 中文 🐦 \"comillas\" \\barra\n\t\u0000");
        require(BirdStatuses.decode(BirdStatuses.encode(unusual)).equals(unusual),
                "JSON escaping must retain Unicode, quotes, backslashes and control characters");
    }

    public static void onlyCompleteJsonStringArraysUseTheReservedFormat() {
        String prefix = BirdStatuses.ENCODED_PREFIX;
        require(BirdStatuses.decode(prefix + "[]").isEmpty(),
                "An explicit empty array must be accepted as no selection");
        require(BirdStatuses.decode(prefix + "[\"f5\",\" B0 \",\"F5\"]").equals(List.of("F5", "B0")),
                "Decoded arrays must normalize and deduplicate official codes too");
        for (String invalid : List.of("", "F5", "{}", "[null]", "[1]", "[true]", "[[\"F5\"]]",
                "[\"F5\",]", "[\"F5\"", "[\"F5\"] trailing", "[\"F5\"] [\"B0\"]")) {
            String opaque = prefix + invalid;
            require(BirdStatuses.decode(opaque).equals(List.of(opaque)),
                    "Malformed, mixed-type or partial prefixed data must remain opaque: " + invalid);
        }
        List<String> decoded = BirdStatuses.decode(prefix + "[\"F5\",\"B0\"]");
        try {
            decoded.add("E0");
            throw new AssertionError("Decoded selections must be immutable");
        } catch (UnsupportedOperationException expected) {
            // Immutable values can be shared safely with form and report projections.
        }
    }

    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }

    public static void main(String[] args) {
        catalogContainsEveryOfficialCodeExactlyOnce();
        statusCanBeResolvedAndDisplayedByCode();
        multipleStatusesPreserveOrderAndNormalizeOnlyOfficialCodes();
        opaqueHistoricalStatusesAreNeverSplitOrReinterpreted();
        onlyCompleteJsonStringArraysUseTheReservedFormat();
        System.out.println("BirdStatusCatalogTest: PASS");
    }
}

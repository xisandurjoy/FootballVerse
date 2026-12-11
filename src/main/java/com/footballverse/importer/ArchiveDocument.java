package com.footballverse.importer;

import org.bson.Document;
import tools.jackson.databind.JsonNode;

import java.util.ArrayList;

final class ArchiveDocument {
    private ArchiveDocument() {}

    static Document from(JsonNode source) {
        var document = new Document();
        source.properties().forEach(entry -> document.put(entry.getKey(), value(entry.getValue())));
        return document;
    }

    private static Object value(JsonNode source) {
        return switch (source.getNodeType()) {
            case OBJECT -> from(source);
            case ARRAY -> {
                var values = new ArrayList<>(source.size());
                for (var item : source) values.add(value(item));
                yield values;
            }
            case STRING -> source.asString();
            case NUMBER -> source.numberValue();
            case BOOLEAN -> source.asBoolean();
            case NULL -> null;
            default -> throw new IllegalArgumentException("Unsupported value in the historical archive");
        };
    }
}

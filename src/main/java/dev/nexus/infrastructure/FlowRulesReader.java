package dev.nexus.infrastructure;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.nexus.domain.FlowRules;
import dev.nexus.domain.SqlFlow;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Reads the flow rules a user declares. The file is not trusted: its size is limited, unknown fields, duplicate keys
 * and wrong types are refused, and nothing in it is executed, loaded as a class or used as a path.
 */
public final class FlowRulesReader {

    public static final int MAX_BYTES = 256 * 1024;
    private static final Set<String> TOP = Set.of("version", "inputs", "sinks", "propagators");
    private static final Set<String> INPUT_FIELDS = Set.of("owner", "methods", "kind");
    private static final Set<String> SINK_FIELDS = Set.of("owner", "methods", "argument");
    private static final Set<String> PROPAGATOR_FIELDS = Set.of("owner", "methods");

    private FlowRulesReader() {
    }

    /** @throws IllegalArgumentException with a message that names the problem, never the file content */
    public static FlowRules read(Path file) {
        if (!Files.isRegularFile(file)) {
            throw new IllegalArgumentException("the flow rules file is not a regular file");
        }
        byte[] bytes;
        try (InputStream in = Files.newInputStream(file)) {
            bytes = in.readNBytes(MAX_BYTES + 1);
        } catch (IOException e) {
            throw new IllegalArgumentException("the flow rules file cannot be read");
        }
        return parse(bytes);
    }

    public static FlowRules parse(byte[] bytes) {
        if (bytes.length > MAX_BYTES) {
            throw new IllegalArgumentException("the flow rules file is larger than " + MAX_BYTES + " bytes");
        }
        JsonNode root;
        try {
            ObjectMapper mapper = new ObjectMapper();
            mapper.enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION);
            mapper.enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
            root = mapper.readTree(bytes);
        } catch (IOException e) {
            throw new IllegalArgumentException("the flow rules file is not valid JSON");
        }
        if (root == null || !root.isObject()) {
            throw new IllegalArgumentException("the flow rules file must be a JSON object");
        }
        onlyFields(root, TOP, "the file");
        if (!root.has("version") || !root.get("version").isInt() || root.get("version").intValue() != 1) {
            throw new IllegalArgumentException("version must be 1");
        }
        List<FlowRules.InputRule> inputs = new ArrayList<>();
        for (JsonNode rule : list(root, "inputs")) {
            onlyFields(rule, INPUT_FIELDS, "an input rule");
            String kind = rule.has("kind") ? text(rule, "kind") : SqlFlow.FlowSource.INPUT_API;
            inputs.add(new FlowRules.InputRule(text(rule, "owner"), methods(rule), kind));
        }
        List<FlowRules.SinkRule> sinks = new ArrayList<>();
        for (JsonNode rule : list(root, "sinks")) {
            onlyFields(rule, SINK_FIELDS, "a sink rule");
            Integer argument = null;
            if (rule.has("argument")) {
                if (!rule.get("argument").isInt()) {
                    throw new IllegalArgumentException("argument must be an integer");
                }
                argument = rule.get("argument").intValue();
            }
            sinks.add(new FlowRules.SinkRule(text(rule, "owner"), methods(rule), argument));
        }
        List<FlowRules.PropagatorRule> propagators = new ArrayList<>();
        for (JsonNode rule : list(root, "propagators")) {
            onlyFields(rule, PROPAGATOR_FIELDS, "a propagator rule");
            propagators.add(new FlowRules.PropagatorRule(text(rule, "owner"), methods(rule)));
        }
        return new FlowRules(inputs, sinks, propagators, sha256(bytes));
    }

    private static void onlyFields(JsonNode node, Set<String> allowed, String where) {
        if (!node.isObject()) {
            throw new IllegalArgumentException(where + " must be a JSON object");
        }
        Iterator<String> names = node.fieldNames();
        while (names.hasNext()) {
            if (!allowed.contains(names.next())) {
                throw new IllegalArgumentException("unknown field in " + where);
            }
        }
    }

    private static List<JsonNode> list(JsonNode root, String field) {
        List<JsonNode> out = new ArrayList<>();
        if (!root.has(field)) {
            return out;
        }
        JsonNode array = root.get(field);
        if (!array.isArray()) {
            throw new IllegalArgumentException(field + " must be a list");
        }
        if (array.size() > FlowRules.MAX_RULES) {
            throw new IllegalArgumentException("more than " + FlowRules.MAX_RULES + " rules");
        }
        array.forEach(out::add);
        return out;
    }

    private static String text(JsonNode rule, String field) {
        JsonNode value = rule.get(field);
        if (value == null || !value.isTextual()) {
            throw new IllegalArgumentException(field + " must be text");
        }
        return value.textValue();
    }

    private static Set<String> methods(JsonNode rule) {
        JsonNode value = rule.get("methods");
        if (value == null || !value.isArray()) {
            throw new IllegalArgumentException("methods must be a list of names");
        }
        Set<String> names = new LinkedHashSet<>();
        for (JsonNode name : value) {
            if (!name.isTextual()) {
                throw new IllegalArgumentException("methods must be a list of names");
            }
            names.add(name.textValue());
        }
        return names;
    }

    private static String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}

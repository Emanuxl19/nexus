package dev.nexus;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.nexus.domain.AnalysisResult;
import dev.nexus.domain.Diagnostic;
import dev.nexus.domain.Evidence;
import dev.nexus.domain.EvidenceStatus;
import dev.nexus.domain.Finding;
import dev.nexus.export.MarkdownExporter;
import dev.nexus.testing.Fixtures;
import dev.nexus.testing.JarBuilder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class EndpointTest {

    @TempDir
    Path temp;

    @Test
    void t10_typeAndMethodMappingsAreCombined() {
        AnalysisResult result = Fixtures.analyze(Fixtures.write(temp, "orders.jar", new JarBuilder()
                .manifest()
                .fixtureClass("", Fixtures.ORDER_CONTROLLER)
                .build()));

        assertFalse(result.partial());
        assertEquals(Set.of("GET /orders/{id}", "POST /orders", "GET /orders/search", "POST /orders/search",
                "GET /orders/query", "POST /orders/query", "ANY /orders/any", "DELETE /orders/{id}",
                "PUT /orders/{id}"), routes(result));
        assertEquals(9, endpoints(result).size());

        Finding search = endpoint(result, "GET", "/orders/search");
        assertEquals(EvidenceStatus.OBSERVED, search.status());
        assertEquals("fixtures.web.OrderController#search(Ljava/lang/String;)Ljava/lang/String;", search.subject());
        assertEquals(List.of("application/json"), search.value().get("produces"));
        assertEquals(List.of("q"), search.value().get("params"));
        assertEquals("org.springframework.web.bind.annotation.RequestMapping",
                search.value().get("mappingAnnotation"));
        assertEquals(true, search.value().get("controllerStereotype"));
        assertEquals(false, search.value().get("unresolvedPlaceholder"));
        Evidence evidence = search.evidence().get(0);
        assertEquals("fixtures/web/OrderController.class", evidence.entry());
        assertEquals("fixtures.web.OrderController", evidence.className());
        assertEquals("search", evidence.methodName());
        assertEquals("(Ljava/lang/String;)Ljava/lang/String;", evidence.descriptor());
        assertEquals(Evidence.CLASSFILE_ANNOTATION, evidence.source());
        assertNull(evidence.sourceLine());
        assertNull(evidence.instructionOrdinal());
        assertFalse(search.limitations().isEmpty());

        assertEquals(List.of("X-Confirm=yes"), endpoint(result, "DELETE", "/orders/{id}").value().get("headers"));
        assertEquals(List.of("application/json"), endpoint(result, "PUT", "/orders/{id}").value().get("consumes"));
        assertTrue(endpoints(result).stream().noneMatch(f -> f.subject().contains("notMapped")));
        assertEquals(endpoints(result).size(),
                endpoints(result).stream().map(Finding::id).collect(Collectors.toSet()).size());
    }

    @Test
    void composedAnnotationsContributeTheirMappingWithAliasedAttributesApplied() {
        AnalysisResult result = Fixtures.analyze(Fixtures.write(temp, "composed.jar", new JarBuilder()
                .manifest()
                .fixtureClass("", "fixtures/web/ComposedController")
                .fixtureClass("", Fixtures.AUDITED_GET)
                .fixtureClass("", "fixtures/web/AliasedGet")
                .fixtureClass("", "fixtures/web/VersionOne")
                .build()));

        assertFalse(result.partial());
        assertEquals(Set.of("GET /v1", "GET /v1/aliased"), routes(result));
        Finding aliased = endpoint(result, "GET", "/v1/aliased");
        assertEquals("fixtures.web.ComposedController#aliased()Ljava/lang/String;", aliased.subject());
        assertEquals(EvidenceStatus.INFERRED, aliased.status());
        assertEquals(List.of("fixtures.web.VersionOne", "fixtures.web.AliasedGet"),
                aliased.value().get("viaAnnotations"));
        Finding audited = endpoint(result, "GET", "/v1");
        assertEquals("fixtures.web.ComposedController#audited()Ljava/lang/String;", audited.subject());
        assertEquals(EvidenceStatus.INFERRED, audited.status());
        assertEquals(List.of("fixtures.web.VersionOne", "fixtures.web.AuditedGet"),
                audited.value().get("viaAnnotations"));
        assertEquals("org.springframework.web.bind.annotation.RequestMapping",
                audited.value().get("mappingAnnotation"));
        assertEquals(true, audited.value().get("controllerStereotype"));
        assertTrue(audited.limitations().contains(
                "Mapping declared through a composed annotation; resolved from its meta-annotation only"));

        assertEquals(List.of(), result.diagnostics().stream().map(Diagnostic::code).toList());
    }

    @Test
    void t11_unsupportedMappingsProduceDiagnosticsInsteadOfInventedRoutes() {
        AnalysisResult result = Fixtures.analyze(Fixtures.write(temp, "edge.jar", new JarBuilder()
                .manifest()
                .fixtureClass("", Fixtures.ROOT_CONTROLLER)
                .fixtureClass("", Fixtures.CONFLICT_CONTROLLER)
                .fixtureClass("", Fixtures.AUDITED_GET)
                .fixtureClass("", Fixtures.CONTRACT_API)
                .build()));

        assertFalse(result.partial(), "unsupported mappings are warnings, not unread input");
        assertEquals(Set.of("GET ", "GET ${app.status-path}", "GET /contract"), routes(result));

        Finding placeholder = endpoint(result, "GET", "${app.status-path}");
        assertEquals(true, placeholder.value().get("unresolvedPlaceholder"));
        assertTrue(Fixtures.hasDiagnostic(result, "MAPPING_PLACEHOLDER_UNRESOLVED"));

        assertEquals(1, Fixtures.diagnostics(result, "MAPPING_ALIAS_CONFLICT").size());
        assertTrue(Fixtures.diagnostics(result, "MAPPING_ALIAS_CONFLICT").get(0).message().contains("conflicting"));
        assertFalse(Fixtures.hasDiagnostic(result, "COMPOSED_MAPPING_UNSUPPORTED"));
        assertEquals("fixtures/web/ContractApi.class",
                Fixtures.diagnostics(result, "MAPPING_ON_ABSTRACT_TYPE").get(0).entry());

        for (Finding finding : endpoints(result)) {
            String path = String.valueOf(finding.value().get("path"));
            assertFalse(path.contains("by-value") || path.contains("by-path") || path.contains("audited"), path);
        }
        assertEquals(true, endpoint(result, "GET", "").value().get("controllerStereotype"));
        assertEquals(false, endpoint(result, "GET", "/contract").value().get("controllerStereotype"));
    }

    @Test
    void t17_artifactWithoutEndpointsYieldsEmptyListAndExternalReferences() {
        AnalysisResult result = Fixtures.analyze(Fixtures.write(temp, "simple.jar", Fixtures.simpleJar().build()));

        assertFalse(result.partial());
        assertTrue(endpoints(result).isEmpty());
        assertTrue(result.findings().isEmpty());
        assertFalse(result.limitations().isEmpty());
        assertTrue(result.externalPackages().stream().anyMatch(p -> p.name().equals("java.util") && p.jdk()));
        assertTrue(result.externalPackages().stream().noneMatch(p -> p.name().equals("fixtures.simple")));
        assertTrue(result.callEdges().stream().anyMatch(e -> "java.util.List".equals(e.site().owner())
                && e.resolution() == dev.nexus.domain.Resolution.EXTERNAL));

        String markdown = new String(new MarkdownExporter().export(result), StandardCharsets.UTF_8);
        assertTrue(markdown.contains("No supported request mapping annotation was found."));
    }

    private static List<Finding> endpoints(AnalysisResult result) {
        return result.findings().stream().filter(f -> f.kind().equals(Finding.DECLARED_ENDPOINT)).toList();
    }

    private static Set<String> routes(AnalysisResult result) {
        return endpoints(result).stream()
                .map(f -> f.value().get("httpMethod") + " " + f.value().get("path")).collect(Collectors.toSet());
    }

    private static Finding endpoint(AnalysisResult result, String httpMethod, String path) {
        return endpoints(result).stream()
                .filter(f -> httpMethod.equals(f.value().get("httpMethod")) && path.equals(f.value().get("path")))
                .findFirst().orElseThrow(() -> new AssertionError("no endpoint " + httpMethod + " " + path));
    }
}

package dev.nexus;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import dev.nexus.analysis.CallGraphBuilder;
import dev.nexus.analysis.FindingFactory;
import dev.nexus.domain.AnalysisOptions;
import dev.nexus.domain.AnalysisResult;
import dev.nexus.domain.AnnotationInfo;
import dev.nexus.domain.ArtifactInfo;
import dev.nexus.domain.ArtifactLayout;
import dev.nexus.domain.Bootstrap;
import dev.nexus.domain.CallEdge;
import dev.nexus.domain.CallKind;
import dev.nexus.domain.CallSite;
import dev.nexus.domain.ClassInfo;
import dev.nexus.domain.ClassOrigin;
import dev.nexus.domain.Dependency;
import dev.nexus.domain.Diagnostic;
import dev.nexus.domain.EnumConstant;
import dev.nexus.domain.Evidence;
import dev.nexus.domain.EvidenceStatus;
import dev.nexus.domain.ExternalPackage;
import dev.nexus.domain.FieldInfo;
import dev.nexus.domain.Finding;
import dev.nexus.domain.MethodId;
import dev.nexus.domain.MethodInfo;
import dev.nexus.domain.Resolution;
import dev.nexus.export.GraphMlExporter;
import dev.nexus.export.JsonExporter;
import dev.nexus.export.MarkdownExporter;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.junit.jupiter.api.Test;

/**
 * Exports one hand-built result in every format and compares each report, byte for byte, with a reviewed file under
 * src/test/resources/dev/nexus/golden. The model is built here instead of analysed from a fixture so that the
 * expected text does not depend on the compiler that produced the fixture classes.
 *
 * <p>After an intended change to a report format, run the test once with -Dnexus.golden.update=true, read the diff of
 * the golden files, and commit them together with the change.
 */
class GoldenReportTest {

    private static final String RESOURCE_DIR = "dev/nexus/golden/";
    private static final String ENTRY = "BOOT-INF/classes/app/Orders.class";
    private static final String WEB = "org.springframework.web.bind.annotation.";

    @Test
    void jsonReportMatchesTheReviewedFile() throws IOException {
        assertMatchesGolden("report.json", new JsonExporter().export(result()));
    }

    @Test
    void markdownReportMatchesTheReviewedFile() throws IOException {
        assertMatchesGolden("report.md", new MarkdownExporter().export(result()));
    }

    @Test
    void graphMlMatchesTheReviewedFile() throws IOException {
        assertMatchesGolden("calls.graphml", new GraphMlExporter().export(new CallGraphBuilder().build(result())));
    }

    private static void assertMatchesGolden(String name, byte[] actual) throws IOException {
        String text = new String(actual, StandardCharsets.UTF_8);
        if (Boolean.getBoolean("nexus.golden.update")) {
            Path target = Path.of("src", "test", "resources").resolve(RESOURCE_DIR).resolve(name);
            Files.createDirectories(target.getParent());
            Files.writeString(target, text, StandardCharsets.UTF_8);
            return;
        }
        try (InputStream in = GoldenReportTest.class.getResourceAsStream("/" + RESOURCE_DIR + name)) {
            assertNotNull(in, "golden file missing: " + name);
            assertEquals(new String(in.readAllBytes(), StandardCharsets.UTF_8), text, name);
        }
    }

    private static AnalysisResult result() {
        TreeMap<String, String> manifest = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        manifest.put("Main-Class", "org.springframework.boot.loader.launch.JarLauncher");
        manifest.put("Start-Class", "app.Orders");
        ArtifactInfo artifact = new ArtifactInfo("orders <1.0>.jar", "ab".repeat(32), 12_345L,
                ArtifactLayout.SPRING_BOOT_JAR, manifest, true);

        AnnotationInfo controller = new AnnotationInfo(WEB + "RestController",
                "Lorg/springframework/web/bind/annotation/RestController;", true, Map.of());
        Map<String, Object> mappingValues = new LinkedHashMap<>();
        mappingValues.put("value", List.of("/orders/{id}"));
        mappingValues.put("method", List.of(new EnumConstant(WEB + "RequestMethod", "GET")));
        AnnotationInfo mapping = new AnnotationInfo(WEB + "RequestMapping",
                "Lorg/springframework/web/bind/annotation/RequestMapping;", true, mappingValues);
        FieldInfo field = new FieldInfo("repository", "Lapp/Repo;", null, 0x12, List.of("private", "final"),
                List.of(new AnnotationInfo("jakarta.inject.Inject", "Ljakarta/inject/Inject;", true, Map.of())));
        MethodInfo find = new MethodInfo("find", "(J)Lapp/Order;", "(J)Lapp/Order<TT;>;", 1, List.of("public"),
                List.of("java.io.IOException"), List.of(mapping), true, 9, 42);
        MethodInfo weird = new MethodInfo("we|rd<b>`x`", "()V", null, 0x1009, List.of("public", "static",
                "synthetic"), List.of(), List.of(), false, 0, null);
        ClassInfo orders = new ClassInfo(ENTRY, ClassOrigin.APPLICATION, 17, "app.Orders", 61, 0, 0x21,
                List.of("public"), "java.lang.Object", List.of("java.io.Serializable"), null, "Orders.java",
                List.of(controller), List.of(field), List.of(find, weird), List.of("app.Order", "app.Repo"));
        ClassInfo repo = new ClassInfo("BOOT-INF/lib/data-1.0.jar!/app/Repo.class", ClassOrigin.LIBRARY, null,
                "app.Repo", 52, 3, 0x601, List.of("public", "abstract", "interface"), null, List.of(), null, null,
                List.of(), List.of(), List.of(new MethodInfo("load", "(J)Lapp/Order;", null, 0x401,
                        List.of("public", "abstract"), List.of(), List.of(), false, 0, null),
                        new MethodInfo("audit", "()V", null, 1, List.of("public"), List.of(), List.of(), true, 1,
                                null)), List.of());

        MethodId caller = new MethodId(ENTRY, "app.Orders", "find", "(J)Lapp/Order;");
        CallEdge declared = new CallEdge(new CallSite(caller, 3, 44, "INVOKEINTERFACE", "app.Repo", "load",
                "(J)Lapp/Order;", null), CallKind.INTERFACE_REFERENCE, Resolution.DECLARED_IN_ARTIFACT, "app.Repo",
                "BOOT-INF/lib/data-1.0.jar!/app/Repo.class");
        CallEdge inherited = new CallEdge(new CallSite(caller, 4, 44, "INVOKEVIRTUAL", "app.Orders", "audit", "()V",
                null), CallKind.VIRTUAL_REFERENCE, Resolution.DECLARED_ON_SUPERTYPE, "app.Repo",
                "BOOT-INF/lib/data-1.0.jar!/app/Repo.class");
        CallEdge external = new CallEdge(new CallSite(caller, 5, null, "INVOKESTATIC", "ext.Audit<&>", "log",
                "(Ljava/lang/String;)V", null), CallKind.DIRECT_REFERENCE, Resolution.EXTERNAL, null, null);
        CallEdge unresolved = new CallEdge(new CallSite(caller, 6, 45, "INVOKEVIRTUAL", "app.Orders", "gone",
                "()V", null), CallKind.UNRESOLVED, Resolution.NOT_DECLARED_ON_OWNER, null, null);
        CallEdge dynamic = new CallEdge(new CallSite(caller, 7, 46, "INVOKEDYNAMIC", null, "apply",
                "()Ljava/util/function/Function;", new Bootstrap("java.lang.invoke.LambdaMetafactory",
                        "metafactory", "()V", List.of("app.Orders#lambda$find$0(J)Lapp/Order;"))),
                CallKind.DYNAMIC_SITE, Resolution.NOT_APPLICABLE, null, null);

        List<Dependency> dependencies = List.of(
                new Dependency(Dependency.EMBEDDED_COORDINATES, "orders", "META-INF/maven/app/orders/pom.properties",
                        "app", "orders", "1.0", EvidenceStatus.OBSERVED, "POM_PROPERTIES", null, null, false),
                new Dependency(Dependency.MANIFEST_CLASS_PATH, "extra.jar", "META-INF/MANIFEST.MF", null, null,
                        null, EvidenceStatus.UNKNOWN, "FILE_NAME", null, null, false),
                new Dependency(Dependency.NESTED_LIBRARY, "data-1.0.jar", "BOOT-INF/lib/data-1.0.jar", null, "data",
                        "1.0", EvidenceStatus.INFERRED, "FILE_NAME", "cd".repeat(32), 678L, true));
        List<ExternalPackage> packages = List.of(new ExternalPackage("ext", 1, false),
                new ExternalPackage("java.lang", 2, true));

        FindingFactory factory = new FindingFactory(artifact.sha256());
        Map<String, Object> endpoint = new LinkedHashMap<>();
        endpoint.put("httpMethod", "GET");
        endpoint.put("path", "/orders/{id}");
        endpoint.put("consumes", List.of());
        endpoint.put("produces", List.of("application/json"));
        endpoint.put("params", List.of());
        endpoint.put("headers", List.of());
        endpoint.put("mappingAnnotation", WEB + "RequestMapping");
        endpoint.put("controllerStereotype", true);
        endpoint.put("unresolvedPlaceholder", false);
        Finding endpointFinding = factory.create(Finding.DECLARED_ENDPOINT, EvidenceStatus.OBSERVED,
                "app.Orders#find(J)Lapp/Order;", endpoint,
                new Evidence(ENTRY, "app.Orders", "find", "(J)Lapp/Order;", null, null,
                        Evidence.CLASSFILE_ANNOTATION),
                List.of("Runtime routing not verified"));
        Map<String, Object> sql = new LinkedHashMap<>();
        sql.put("sql", "select * from orders where id = <redacted> | `x`");
        sql.put("originalLength", 48);
        sql.put("truncated", false);
        Finding sqlFinding = factory.create(Finding.SQL_STRING, EvidenceStatus.OBSERVED,
                "app.Orders#find(J)Lapp/Order;@2", sql,
                new Evidence(ENTRY, "app.Orders", "find", "(J)Lapp/Order;", 43, 2, Evidence.CLASSFILE_CONSTANT),
                List.of("String constant that resembles SQL; not shown to be executed as a query"));
        Finding jdbcFinding = factory.create(Finding.JDBC_CALL, EvidenceStatus.OBSERVED,
                "app.Orders#find(J)Lapp/Order;@3", Map.of("owner", "java.sql.Statement", "name", "executeQuery",
                        "descriptor", "(Ljava/lang/String;)Ljava/sql/ResultSet;", "opcode", "INVOKEINTERFACE"),
                new Evidence(ENTRY, "app.Orders", "find", "(J)Lapp/Order;", 44, 3,
                        Evidence.CLASSFILE_INSTRUCTION),
                List.of("Symbolic call reference; execution and the statement actually sent are not verified"));
        Finding transactional = factory.create(Finding.TRANSACTIONAL_ANNOTATION, EvidenceStatus.OBSERVED,
                "app.Orders", Map.of("annotation", "jakarta.transaction.Transactional", "scope", "TYPE"),
                new Evidence(ENTRY, "app.Orders", null, null, null, null, Evidence.CLASSFILE_ANNOTATION),
                List.of("Annotation presence only; runtime transaction or query behaviour is not verified"));

        List<Diagnostic> diagnostics = List.of(
                Diagnostic.error("CLASS_PARSE_FAILED", "class file is malformed (EOF)\nsecond line | `tick`",
                        "BOOT-INF/classes/app/Broken.class"),
                Diagnostic.info("MODULE_DESCRIPTOR_NOT_ANALYZED", "1 module-info.class entries were found", null),
                Diagnostic.warning("UNSUPPORTED_LAYOUT", "WEB-INF entries found <script>alert(1)</script>", null));

        return new AnalysisResult(AnalysisResult.SCHEMA_VERSION, artifact,
                AnalysisOptions.defaults().withTargetJava(17).withIncludeLibs(true), List.of(orders, repo),
                List.of(declared, inherited, external, unresolved, dynamic), dependencies, packages,
                List.of(endpointFinding, sqlFinding, jdbcFinding, transactional), diagnostics,
                List.of("The artifact is never executed.", "Original source code is not reconstructed."), true);
    }
}

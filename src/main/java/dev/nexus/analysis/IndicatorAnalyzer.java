package dev.nexus.analysis;

import dev.nexus.domain.AnnotationInfo;
import dev.nexus.domain.CallEdge;
import dev.nexus.domain.CallSite;
import dev.nexus.domain.ClassInfo;
import dev.nexus.domain.Evidence;
import dev.nexus.domain.EvidenceStatus;
import dev.nexus.domain.Finding;
import dev.nexus.domain.MethodInfo;
import dev.nexus.domain.StringConstant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Technical indicators of data access: JDBC/JPA call references, SQL-looking string constants and transactional
 * annotations. Each is a static observation; none states that a query runs or what the business rule is.
 */
public final class IndicatorAnalyzer {

    private static final Set<String> JDBC_OWNERS = Set.of(
            "java.sql.Connection", "java.sql.Statement", "java.sql.PreparedStatement", "java.sql.CallableStatement",
            "java.sql.DriverManager", "javax.sql.DataSource",
            "org.springframework.jdbc.core.JdbcTemplate",
            "org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate",
            "org.springframework.jdbc.core.simple.JdbcClient");
    private static final Set<String> JDBC_METHODS = Set.of(
            "getConnection", "prepareStatement", "prepareCall", "createStatement", "execute", "executeQuery",
            "executeUpdate", "executeBatch", "executeLargeUpdate", "query", "queryForObject", "queryForList",
            "queryForMap", "queryForRowSet", "queryForStream", "update", "batchUpdate", "sql");
    private static final Set<String> JPA_OWNERS = Set.of(
            "jakarta.persistence.EntityManager", "javax.persistence.EntityManager");
    private static final Set<String> JPA_METHODS = Set.of(
            "createQuery", "createNativeQuery", "createNamedQuery", "createStoredProcedureQuery", "persist", "merge",
            "remove", "find");
    private static final Set<String> TRANSACTIONAL = Set.of(
            "org.springframework.transaction.annotation.Transactional", "jakarta.transaction.Transactional",
            "javax.transaction.Transactional");
    private static final Set<String> QUERY_ANNOTATIONS = Set.of(
            "org.springframework.data.jpa.repository.Query", "org.springframework.data.jdbc.repository.query.Query",
            "jakarta.persistence.NamedQuery", "javax.persistence.NamedQuery");

    private static final List<String> CALL_LIMITATIONS = List.of(
            "Symbolic call reference; execution and the statement actually sent are not verified");
    private static final List<String> SQL_LIMITATIONS = List.of(
            "String constant that resembles SQL; not shown to be executed as a query",
            "Quoted literals and credential-like assignments are redacted; text may be truncated");
    private static final List<String> ANNOTATION_LIMITATIONS = List.of(
            "Annotation presence only; runtime transaction or query behaviour is not verified");

    public List<Finding> analyze(List<ClassInfo> classes, List<CallEdge> callEdges, List<StringConstant> strings,
            FindingFactory factory) {
        List<Finding> findings = new ArrayList<>();
        for (CallEdge edge : callEdges) {
            CallSite site = edge.site();
            if (site.owner() == null) {
                continue;
            }
            if (JDBC_OWNERS.contains(site.owner()) && JDBC_METHODS.contains(site.name())) {
                findings.add(callFinding(Finding.JDBC_CALL, site, factory));
            } else if (JPA_OWNERS.contains(site.owner()) && JPA_METHODS.contains(site.name())) {
                findings.add(callFinding(Finding.JPA_CALL, site, factory));
            }
        }
        for (StringConstant constant : strings) {
            if (SqlText.looksLikeSql(constant.value())) {
                findings.add(sqlFinding(constant, factory));
            }
        }
        for (ClassInfo info : classes) {
            annotationFindings(info, null, info.annotations(), factory, findings);
            for (MethodInfo method : info.methods()) {
                annotationFindings(info, method, method.annotations(), factory, findings);
            }
        }
        return findings;
    }

    private static Finding callFinding(String kind, CallSite site, FindingFactory factory) {
        Map<String, Object> value = new LinkedHashMap<>();
        value.put("owner", site.owner());
        value.put("name", site.name());
        value.put("descriptor", site.descriptor());
        value.put("opcode", site.opcode());
        String subject = site.caller().display() + "@" + site.instructionOrdinal();
        Evidence evidence = new Evidence(site.caller().entry(), site.caller().className(), site.caller().name(),
                site.caller().descriptor(), site.sourceLine(), site.instructionOrdinal(),
                Evidence.CLASSFILE_INSTRUCTION);
        return factory.create(kind, EvidenceStatus.OBSERVED, subject, value, evidence, CALL_LIMITATIONS);
    }

    private static Finding sqlFinding(StringConstant constant, FindingFactory factory) {
        Map<String, Object> value = new LinkedHashMap<>();
        value.put("sql", SqlText.redact(constant.value()));
        value.put("originalLength", constant.value().length());
        value.put("truncated", SqlText.truncated(constant.value()));
        String subject = constant.method().display() + "@" + constant.instructionOrdinal();
        Evidence evidence = new Evidence(constant.method().entry(), constant.method().className(),
                constant.method().name(), constant.method().descriptor(), constant.sourceLine(),
                constant.instructionOrdinal(), Evidence.CLASSFILE_CONSTANT);
        return factory.create(Finding.SQL_STRING, EvidenceStatus.OBSERVED, subject, value, evidence,
                SQL_LIMITATIONS);
    }

    private static void annotationFindings(ClassInfo info, MethodInfo method, List<AnnotationInfo> annotations,
            FindingFactory factory, List<Finding> findings) {
        String subject = method == null ? info.name() : info.name() + "#" + method.name() + method.descriptor();
        Evidence evidence = new Evidence(info.entry(), info.name(), method == null ? null : method.name(),
                method == null ? null : method.descriptor(), null, null, Evidence.CLASSFILE_ANNOTATION);
        for (AnnotationInfo annotation : annotations) {
            if (TRANSACTIONAL.contains(annotation.typeName())) {
                Map<String, Object> value = new LinkedHashMap<>();
                value.put("annotation", annotation.typeName());
                value.put("scope", method == null ? "TYPE" : "METHOD");
                findings.add(factory.create(Finding.TRANSACTIONAL_ANNOTATION, EvidenceStatus.OBSERVED, subject,
                        value, evidence, ANNOTATION_LIMITATIONS));
            } else if (QUERY_ANNOTATIONS.contains(annotation.typeName())) {
                Object declared = annotation.values().containsKey("value") ? annotation.values().get("value")
                        : annotation.values().get("query");
                Map<String, Object> value = new LinkedHashMap<>();
                value.put("annotation", annotation.typeName());
                if (declared instanceof String query) {
                    value.put("query", SqlText.redact(query));
                    value.put("originalLength", query.length());
                    value.put("truncated", SqlText.truncated(query));
                }
                findings.add(factory.create(Finding.QUERY_ANNOTATION, EvidenceStatus.OBSERVED, subject, value,
                        evidence, ANNOTATION_LIMITATIONS));
            }
        }
    }
}

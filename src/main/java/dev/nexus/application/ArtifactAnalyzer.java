package dev.nexus.application;

import dev.nexus.analysis.CallReferenceAnalyzer;
import dev.nexus.analysis.ClassIndex;
import dev.nexus.analysis.DependencyAnalyzer;
import dev.nexus.analysis.EndpointAnalyzer;
import dev.nexus.analysis.FindingFactory;
import dev.nexus.analysis.IndicatorAnalyzer;
import dev.nexus.analysis.SecurityObservationAnalyzer;
import dev.nexus.analysis.SqlInjectionAnalyzer;
import dev.nexus.analysis.SqlText;
import dev.nexus.archive.ArchiveScan;
import dev.nexus.archive.ArchiveScanner;
import dev.nexus.archive.ClassEntry;
import dev.nexus.archive.LayoutResolver;
import dev.nexus.archive.LayoutResolver.EntryKind;
import dev.nexus.archive.ZipStructure;
import dev.nexus.bytecode.ClassFileParser;
import dev.nexus.bytecode.ClassParseException;
import dev.nexus.bytecode.ParseBudget;
import dev.nexus.bytecode.ParsedClass;
import dev.nexus.bytecode.SqlFlowPass;
import dev.nexus.domain.AnalysisLimits;
import dev.nexus.domain.AnalysisOptions;
import dev.nexus.domain.AnalysisResult;
import dev.nexus.domain.ArtifactInfo;
import dev.nexus.domain.ArtifactLayout;
import dev.nexus.domain.CallEdge;
import dev.nexus.domain.CallSite;
import dev.nexus.domain.ClassInfo;
import dev.nexus.domain.SecurityObservation;
import dev.nexus.domain.SqlFlow;
import dev.nexus.domain.ClassOrigin;
import dev.nexus.domain.Dependency;
import dev.nexus.domain.ExternalPackage;
import dev.nexus.domain.Finding;
import dev.nexus.domain.FlowRules;
import dev.nexus.domain.StringConstant;
import dev.nexus.infrastructure.Deadline;
import dev.nexus.infrastructure.DiagnosticLog;
import dev.nexus.infrastructure.Hashing;
import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * Runs the pipeline: validate and hash, scan the archive, parse class files, select the effective classes, analyze,
 * and assemble a deterministic result. The artifact is only read as bytes; nothing from it is executed or loaded.
 */
public final class ArtifactAnalyzer {

    private static final Comparator<Finding> FINDING_ORDER = Comparator
            .comparing(Finding::kind)
            .thenComparing(Finding::subject)
            .thenComparing(Finding::id);

    private static final List<String> LIMITATIONS = List.of(
            "The artifact is never executed; results describe class files and archive metadata only.",
            "Original source code is not part of this report; the separate decompile command gives a"
                    + " reconstruction, not the original.",
            "Call references are symbolic. Virtual dispatch, reflection, dependency injection, proxies and"
                    + " invokedynamic targets are not resolved; the type hierarchy is used only to find the"
                    + " declaration an owner inherits, inside the artifact.",
            "Declared request mappings are not proof of routes exposed at run time.",
            "SQL strings, JDBC/JPA references and transactional annotations are static indicators, not confirmed"
                    + " behaviour or business rules.",
            "Dependency coordinates are reported as declared or inferred; no vulnerability data is attached.",
            "ZIP entries are read from local file headers; only the entry count is checked against the central"
                    + " directory, and ZIP64 archives are not checked. The hash and the scan read the file"
                    + " separately.",
            "WAR, AAR, JMOD and module descriptors are not supported layouts.",
            "The time budget is cooperative and is not a sandbox.");

    private record Candidate(String path, String logicalPath, EntryKind kind, Integer release, ParsedClass parsed) {
    }

    private final FlowRules flowRules;
    private final ClassFileParser parser;
    private final ArchiveScanner scanner = new ArchiveScanner();

    public ArtifactAnalyzer() {
        this(FlowRules.none());
    }

    public ArtifactAnalyzer(FlowRules flowRules) {
        this.flowRules = flowRules;
        this.parser = new ClassFileParser(flowRules);
    }

    public AnalysisResult analyze(Path file, AnalysisOptions options) {
        AnalysisLimits limits = options.limits();
        Deadline deadline = Deadline.startingNow(limits.timeBudgetMillis());
        DiagnosticLog log = new DiagnosticLog(limits.maxDiagnostics());
        if (!flowRules.isEmpty()) {
            log.info("FLOW_RULES_APPLIED", flowRules.inputs().size() + " input, " + flowRules.sinks().size()
                    + " sink and " + flowRules.propagators().size() + " propagator rules from a file with SHA-256 "
                    + flowRules.fingerprint(), null);
        }

        long size = validate(file, limits);
        byte[] head = readHead(file);
        String fileName = String.valueOf(file.getFileName());
        String sha256;
        try {
            sha256 = Hashing.sha256Hex(file);
        } catch (IOException e) {
            throw new InputRejectedException("file could not be read: " + fileName);
        }

        if (isClassFile(head)) {
            return analyzeClassFile(file, fileName, sha256, size, options, log);
        }
        if (ZipStructure.startsWithLocalHeader(head) || ZipStructure.startsWithEmptyArchive(head)) {
            return analyzeArchive(file, fileName, sha256, size, options, deadline, log);
        }
        throw new InputRejectedException(
                "unrecognized format: the file starts with neither a class file nor a ZIP signature");
    }

    private AnalysisResult analyzeClassFile(Path file, String fileName, String sha256, long size,
            AnalysisOptions options, DiagnosticLog log) {
        if (size > options.limits().maxEntryBytes()) {
            throw new InputRejectedException("class file is larger than the per-class limit of "
                    + options.limits().maxEntryBytes() + " bytes");
        }
        ParsedClass parsed;
        ParseBudget budget = budget(options.limits());
        try {
            parsed = parser.parse(Files.readAllBytes(file), fileName, ClassOrigin.APPLICATION, null,
                    SqlText::looksLikeSql, budget);
        } catch (IOException e) {
            throw new InputRejectedException("file could not be read: " + fileName);
        } catch (ClassParseException e) {
            throw new InputRejectedException("class file could not be parsed: " + e.getMessage());
        }
        ArtifactInfo artifact = new ArtifactInfo(fileName, sha256, size, ArtifactLayout.CLASS_FILE, null, false);
        reportBudget(budget, options.limits(), log);
        return assemble(artifact, options, List.of(parsed), null, log);
    }

    private AnalysisResult analyzeArchive(Path file, String fileName, String sha256, long size,
            AnalysisOptions options, Deadline deadline, DiagnosticLog log) {
        int declaredEntries;
        try {
            declaredEntries = ZipStructure.declaredEntryCount(file);
        } catch (IOException e) {
            throw new InputRejectedException("file could not be read: " + fileName);
        }

        if (declaredEntries == ZipStructure.NO_END_RECORD) {
            log.error("ARCHIVE_TRUNCATED",
                    "no end-of-central-directory record ends the file; the archive is truncated or malformed and"
                            + " may be missing entries", null);
        }

        List<Candidate> candidates = new ArrayList<>();
        ParseBudget budget = budget(options.limits());
        ArchiveScan scan;
        try (InputStream in = new BufferedInputStream(Files.newInputStream(file))) {
            scan = scanner.scan(in, options, deadline, log, entry -> parseEntry(entry, candidates, budget, log));
        } catch (IOException e) {
            throw new InputRejectedException("file could not be read: " + fileName);
        }
        if (scan.entryCount() == 0 && scan.readFailed()) {
            throw new InputRejectedException("archive is not readable: no entry could be read");
        }

        if (declaredEntries >= 0 && !scan.readFailed() && !scan.stoppedByLimit()
                && declaredEntries != scan.topLevelEntryCount()) {
            log.error("ARCHIVE_ENTRY_COUNT_MISMATCH",
                    "the central directory declares " + declaredEntries + " entries but "
                            + scan.topLevelEntryCount() + " could be read; entries may be hidden or missing", null);
        }
        if (declaredEntries == ZipStructure.COUNT_UNKNOWN && !scan.readFailed() && !scan.stoppedByLimit()) {
            log.error("ARCHIVE_ENTRY_COUNT_UNVERIFIED",
                    "the archive defers its entry count to a ZIP64 record, which is not read; the "
                            + scan.topLevelEntryCount() + " entries that could be read were not checked against it",
                    null);
        }
        reportBudget(budget, options.limits(), log);

        if (scan.warLayout()) {
            log.warning("UNSUPPORTED_LAYOUT",
                    "WEB-INF entries found; WAR layout is not supported and its classes are read as plain entries",
                    null);
        }
        boolean multiRelease = scan.manifest() != null
                && "true".equalsIgnoreCase(String.valueOf(scan.manifest().get("Multi-Release")).trim());
        List<ParsedClass> selected = select(candidates, scan, multiRelease, options.targetJava(), log);

        ArtifactInfo artifact = new ArtifactInfo(fileName, sha256, size,
                scan.bootLayout() ? ArtifactLayout.SPRING_BOOT_JAR : ArtifactLayout.PLAIN_JAR, scan.manifest(),
                multiRelease);
        return assemble(artifact, options, selected, scan, log);
    }

    private void parseEntry(ClassEntry entry, List<Candidate> candidates, ParseBudget budget,
            DiagnosticLog log) {
        ClassOrigin origin = entry.kind() == EntryKind.LIBRARY_CLASS ? ClassOrigin.LIBRARY : ClassOrigin.APPLICATION;
        try {
            ParsedClass parsed = parser.parse(entry.bytes(), entry.path(), origin, entry.release(),
                    SqlText::looksLikeSql, budget);
            candidates.add(new Candidate(entry.path(), entry.logicalPath(), entry.kind(), entry.release(), parsed));
        } catch (ClassParseException e) {
            log.error("CLASS_PARSE_FAILED", e.getMessage() + "; entry skipped", entry.path());
        }
    }

    /**
     * Applies duplicate exclusion and multi-release selection. For each class path the highest versioned entry not
     * above the target release wins, but only when the manifest declares Multi-Release; otherwise versioned
     * entries never replace the base entry.
     */
    private List<ParsedClass> select(List<Candidate> candidates, ArchiveScan scan, boolean multiRelease,
            int targetJava, DiagnosticLog log) {
        Map<String, Candidate> base = new TreeMap<>();
        Map<String, TreeMap<Integer, Candidate>> versions = new TreeMap<>();
        List<Candidate> chosen = new ArrayList<>();
        int versionedEntries = 0;
        for (Candidate candidate : candidates) {
            int nested = candidate.path().indexOf("!/");
            if (scan.duplicateEntries().contains(candidate.path()) || (nested >= 0
                    && scan.duplicateEntries().contains(candidate.path().substring(0, nested)))) {
                continue;
            }
            switch (candidate.kind()) {
                case VERSIONED_CLASS -> {
                    versionedEntries++;
                    versions.computeIfAbsent(candidate.logicalPath(), key -> new TreeMap<>())
                            .put(candidate.release(), candidate);
                }
                case ROOT_CLASS -> base.put(candidate.logicalPath(), candidate);
                default -> chosen.add(candidate);
            }
        }
        TreeSet<String> paths = new TreeSet<>(base.keySet());
        if (multiRelease) {
            paths.addAll(versions.keySet());
        }
        for (String path : paths) {
            Candidate pick = base.get(path);
            TreeMap<Integer, Candidate> variants = versions.get(path);
            if (multiRelease && variants != null) {
                Map.Entry<Integer, Candidate> best = variants.floorEntry(targetJava);
                if (best != null && best.getKey() >= 9) {
                    pick = best.getValue();
                }
            }
            if (pick != null) {
                chosen.add(pick);
            }
        }
        if (!multiRelease && versionedEntries > 0) {
            log.info("VERSIONED_ENTRIES_IGNORED",
                    versionedEntries + " class entries under META-INF/versions were ignored because the manifest"
                            + " does not declare Multi-Release: true", null);
        }

        Map<String, List<Candidate>> byIdentity = new TreeMap<>();
        for (Candidate candidate : chosen) {
            int bang = candidate.path().indexOf("!/");
            String scope = bang < 0 ? "" : candidate.path().substring(0, bang);
            byIdentity.computeIfAbsent(scope + '\u0000' + candidate.parsed().info().name(),
                    key -> new ArrayList<>()).add(candidate);
        }
        List<ParsedClass> selected = new ArrayList<>();
        for (List<Candidate> group : byIdentity.values()) {
            if (group.size() > 1) {
                for (Candidate candidate : group) {
                    log.error("DUPLICATE_CLASS",
                            "class " + candidate.parsed().info().name() + " is defined by more than one entry;"
                                    + " none of them is used", candidate.path());
                }
                continue;
            }
            Candidate candidate = group.get(0);
            ClassInfo info = candidate.parsed().info();
            String expected = info.name().replace('.', '/') + ".class";
            if (!expected.equals(LayoutResolver.classPathWithinRoot(candidate.logicalPath()))) {
                log.warning("CLASS_NAME_PATH_MISMATCH",
                        "entry path does not match the declared class name " + info.name(), candidate.path());
            }
            if (candidate.kind() == EntryKind.ROOT_CLASS && scan.bootLayout()) {
                selected.add(candidate.parsed().withInfo(info.withOrigin(ClassOrigin.CONTAINER_ROOT)));
            } else {
                selected.add(candidate.parsed());
            }
        }
        return selected;
    }

    private AnalysisResult assemble(ArtifactInfo artifact, AnalysisOptions options, List<ParsedClass> parsed,
            ArchiveScan scan, DiagnosticLog log) {
        AnalysisLimits limits = options.limits();
        List<ClassInfo> classes = new ArrayList<>();
        List<CallSite> callSites = new ArrayList<>();
        List<StringConstant> strings = new ArrayList<>();
        List<SqlFlow> sqlFlows = new ArrayList<>();
        List<SecurityObservation> observations = new ArrayList<>();
        int flowSkipped = 0;
        for (ParsedClass item : SqlFlowPass.complete(parsed)) {
            classes.add(item.info());
            callSites.addAll(item.callSites());
            strings.addAll(item.strings());
            sqlFlows.addAll(item.sqlFlows());
            observations.addAll(item.observations());
            flowSkipped += item.flowMethodsSkipped();
        }
        classes.sort(Comparator.comparing(ClassInfo::entry));

        ClassIndex index = new ClassIndex(classes);
        List<CallEdge> callEdges = new CallReferenceAnalyzer().analyze(callSites, index, log);

        FindingFactory factory = new FindingFactory(artifact.sha256());
        List<Finding> findings = new ArrayList<>();
        findings.addAll(new EndpointAnalyzer().analyze(classes, index, callEdges, factory, log));
        findings.addAll(new IndicatorAnalyzer().analyze(classes, callEdges, strings, factory));
        findings.addAll(new SqlInjectionAnalyzer().analyze(sqlFlows, factory));
        findings.addAll(new SecurityObservationAnalyzer().analyze(observations, factory));
        if (flowSkipped > 0) {
            log.warning("SQL_FLOW_SKIPPED", flowSkipped + " methods were not analysed for SQL data flow or security"
                    + " patterns (too large, too much work or not analysable)", null);
        }
        findings.sort(FINDING_ORDER);

        DependencyAnalyzer dependencyAnalyzer = new DependencyAnalyzer();
        List<Dependency> dependencies = scan == null ? List.of()
                : dependencyAnalyzer.dependencies(scan, options.includeLibs());
        List<ExternalPackage> externalPackages = dependencyAnalyzer.externalPackages(classes, index);

        // Call references need no cut here: there is one per call site, and ParseBudget already caps the call sites.
        if (findings.size() > limits.maxFindings()) {
            log.error("OUTPUT_TRUNCATED",
                    "findings were cut from " + findings.size() + " to " + limits.maxFindings(), null);
            findings = findings.subList(0, limits.maxFindings());
        }

        return new AnalysisResult(AnalysisResult.SCHEMA_VERSION, artifact, options, List.copyOf(classes),
                List.copyOf(callEdges), dependencies, externalPackages, List.copyOf(findings), log.sorted(),
                LIMITATIONS, log.hasErrors());
    }

    private static ParseBudget budget(AnalysisLimits limits) {
        return new ParseBudget(limits.maxCallEdges(), limits.maxFindings());
    }

    private static void reportBudget(ParseBudget budget, AnalysisLimits limits, DiagnosticLog log) {
        if (budget.exceeded()) {
            log.error("OUTPUT_TRUNCATED",
                    "more than " + limits.maxCallEdges() + " call references or " + limits.maxFindings()
                            + " retained strings were found; the excess was not recorded", null);
        }
    }

    static long validate(Path file, AnalysisLimits limits) {
        if (!Files.exists(file)) {
            throw new InputRejectedException("file not found: " + file);
        }
        if (!Files.isRegularFile(file)) {
            throw new InputRejectedException("not a regular file: " + file);
        }
        if (!Files.isReadable(file)) {
            throw new InputRejectedException("file is not readable: " + file);
        }
        long size;
        try {
            size = Files.size(file);
        } catch (IOException e) {
            throw new InputRejectedException("file could not be read: " + file);
        }
        if (size > limits.maxInputBytes()) {
            throw new InputRejectedException("file size " + size + " exceeds the input limit of "
                    + limits.maxInputBytes() + " bytes");
        }
        return size;
    }

    static byte[] readHead(Path file) {
        try (InputStream in = Files.newInputStream(file)) {
            return in.readNBytes(4);
        } catch (IOException e) {
            throw new InputRejectedException("file could not be read: " + file);
        }
    }

    static boolean isClassFile(byte[] head) {
        return head.length == 4 && head[0] == (byte) 0xCA && head[1] == (byte) 0xFE && head[2] == (byte) 0xBA
                && head[3] == (byte) 0xBE;
    }
}

package dev.nexus.bytecode;

import dev.nexus.domain.FlowRules;
import dev.nexus.domain.MethodId;
import dev.nexus.domain.SqlFlow;
import dev.nexus.domain.SqlFlow.FlowSource;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Handle;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.IntInsnNode;
import org.objectweb.asm.tree.JumpInsnNode;
import org.objectweb.asm.tree.LabelNode;
import org.objectweb.asm.tree.LookupSwitchInsnNode;
import org.objectweb.asm.tree.TableSwitchInsnNode;
import org.objectweb.asm.tree.TryCatchBlockNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.LineNumberNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TypeInsnNode;
import org.objectweb.asm.tree.VarInsnNode;
import org.objectweb.asm.tree.analysis.Analyzer;
import org.objectweb.asm.tree.analysis.AnalyzerException;
import org.objectweb.asm.tree.analysis.Frame;
import org.objectweb.asm.tree.analysis.SourceInterpreter;
import org.objectweb.asm.tree.analysis.SourceValue;

/**
 * Finds strings that reach the SQL argument of a database call and are derived from a parameter of the same
 * method or from an input-reading API. The analysis is intra-method and flow-insensitive for string builders and
 * arrays; it reads bytes only and never loads a class. Numeric values are never reported as sources because they
 * cannot carry SQL text.
 */
final class SqlFlowScanner {

    static final int MAX_INSTRUCTIONS = 20_000;
    private static final int MAX_DEPTH = 40;
    static final long MAX_FRAME_SLOTS = 10_000_000L;
    private static final int MAX_STEPS = 2_000_000;
    private static final int MAX_CALL_FLOWS_PER_CLASS = 20_000;
    private static final int MAX_FIELD_ROUNDS = 4;
    private static final int MAX_FRAGMENTS = 3;
    private static final int MAX_FRAGMENT_LENGTH = 240;

    private static final Set<String> JDBC_STATEMENT = Set.of("execute", "executeQuery", "executeUpdate",
            "executeLargeUpdate", "addBatch");
    private static final Set<String> TEMPLATE = Set.of("query", "queryForObject", "queryForList", "queryForMap",
            "queryForRowSet", "queryForStream", "update", "batchUpdate", "execute");
    private static final Set<String> QUERY_FACTORY = Set.of("createQuery", "createNativeQuery", "createSQLQuery");
    private static final Map<String, Set<String>> SINKS = Map.ofEntries(
            Map.entry("java/sql/Statement", JDBC_STATEMENT),
            Map.entry("java/sql/Connection", Set.of("prepareStatement", "prepareCall", "nativeSQL")),
            Map.entry("org/springframework/jdbc/core/JdbcTemplate", TEMPLATE),
            Map.entry("org/springframework/jdbc/core/namedparam/NamedParameterJdbcTemplate", TEMPLATE),
            Map.entry("jakarta/persistence/EntityManager", QUERY_FACTORY),
            Map.entry("javax/persistence/EntityManager", QUERY_FACTORY),
            Map.entry("org/hibernate/Session", QUERY_FACTORY));

    private static final Set<String> REST_CALLS = Set.of("getForObject", "getForEntity", "postForObject",
            "postForEntity", "postForLocation", "exchange", "put", "delete", "headForHeaders");
    /** Destinations other than SQL, keyed by owner, a dot and the method name. */
    private static final Map<String, String> OTHER_SINKS = otherSinks();

    private static Map<String, String> otherSinks() {
        Map<String, String> table = new java.util.HashMap<>();
        for (String owner : List.of("java/io/File", "java/io/FileInputStream", "java/io/FileOutputStream",
                "java/io/FileReader", "java/io/FileWriter", "java/io/RandomAccessFile")) {
            table.put(owner + ".<init>", SqlFlow.PATH);
        }
        table.put("java/nio/file/Paths.get", SqlFlow.PATH);
        table.put("java/nio/file/Path.of", SqlFlow.PATH);
        table.put("java/nio/file/Path.resolve", SqlFlow.PATH);
        table.put("java/net/URL.<init>", SqlFlow.SSRF);
        table.put("java/net/URI.create", SqlFlow.SSRF);
        table.put("org/jsoup/Jsoup.connect", SqlFlow.SSRF);
        table.put("java/lang/Runtime.exec", SqlFlow.COMMAND);
        table.put("java/lang/ProcessBuilder.<init>", SqlFlow.COMMAND);
        table.put("java/lang/ProcessBuilder.command", SqlFlow.COMMAND);
        for (String call : REST_CALLS) {
            table.put("org/springframework/web/client/RestTemplate." + call, SqlFlow.SSRF);
        }
        return Map.copyOf(table);
    }

    private static final Set<String> SERVLET_REQUEST_READS = Set.of("getParameter", "getParameterValues",
            "getParameterMap", "getHeader", "getHeaders", "getHeaderNames", "getParameterNames", "getQueryString",
            "getPathInfo", "getRequestURI");
    private static final Set<String> PART_READS = Set.of("getSubmittedFileName", "getHeader");
    private static final Map<String, Set<String>> INPUT_APIS = Map.ofEntries(
            Map.entry("jakarta/servlet/ServletRequest", Set.of("getParameter", "getParameterValues", "getParameterMap")),
            Map.entry("javax/servlet/ServletRequest", Set.of("getParameter", "getParameterValues", "getParameterMap")),
            Map.entry("jakarta/servlet/http/HttpServletRequest", SERVLET_REQUEST_READS),
            Map.entry("javax/servlet/http/HttpServletRequest", SERVLET_REQUEST_READS),
            Map.entry("jakarta/servlet/http/Part", PART_READS),
            Map.entry("javax/servlet/http/Part", PART_READS),
            Map.entry("org/apache/commons/fileupload/FileItem", Set.of("getName", "getString", "getFieldName")),
            Map.entry("org/apache/commons/fileupload/FileItemStream", Set.of("getName", "getFieldName")),
            Map.entry("org/springframework/web/multipart/MultipartFile", Set.of("getOriginalFilename", "getName")),
            Map.entry("javax/servlet/http/Cookie", Set.of("getValue")),
            Map.entry("jakarta/servlet/http/Cookie", Set.of("getValue")),
            Map.entry("java/io/BufferedReader", Set.of("readLine")),
            Map.entry("java/util/Scanner", Set.of("nextLine", "next")));

    private static final Set<String> CONTAINER_READS = Set.of("java/util/Map.get", "java/util/List.get",
            "java/util/Enumeration.nextElement", "java/util/Iterator.next", "java/lang/String.split",
            "java/lang/String.getBytes", "java/lang/String.toCharArray");
    private static final Set<String> LIST_CLASSES = Set.of("java/util/ArrayList", "java/util/LinkedList");
    private static final Set<String> KNOWN_LISTS = Set.of("java/util/ArrayList", "java/util/LinkedList");
    private static final Set<String> KNOWN_MAPS = Set.of("java/util/HashMap", "java/util/LinkedHashMap");
    /** Reads whose result the model can name: a list by constant index, a map by constant key. */
    private static final Set<String> KNOWN_READS = knownReads();

    private static Set<String> knownReads() {
        Set<String> reads = new java.util.HashSet<>();
        for (String owner : List.of("java/util/List", "java/util/ArrayList", "java/util/LinkedList")) {
            reads.add(owner + ".get(I)Ljava/lang/Object;");
        }
        for (String owner : List.of("java/util/Map", "java/util/HashMap", "java/util/LinkedHashMap")) {
            reads.add(owner + ".get" + MAP_GET_DESCRIPTOR);
        }
        return Set.copyOf(reads);
    }
    /** Operations that look at a container without changing it. */
    private static final Set<String> HARMLESS_READS = Set.of("get", "size", "isEmpty", "contains", "containsKey",
            "containsValue");
    /** Instructions that move values around so that a receiver is no longer traceable to its creation. */
    private static final Set<Integer> HIDING_STACK_OPERATIONS = Set.of(Opcodes.DUP_X1, Opcodes.DUP_X2, Opcodes.DUP2,
            Opcodes.DUP2_X1, Opcodes.DUP2_X2, Opcodes.SWAP);
    private static final Set<String> ADD_OWNERS = Set.of("java/util/ArrayList", "java/util/LinkedList", "java/util/List",
            "java/util/Collection");
    private static final Set<String> PROPAGATORS = Set.of("java/net/URLDecoder.decode");
    /** Encoders and decoders whose every argument, bytes included, carries over to the returned value. */
    private static final Set<String> VALUE_PROPAGATORS = Set.of("org/apache/commons/codec/binary/Base64.decodeBase64",
            "java/util/Base64$Decoder.decode", "sun/misc/BASE64Decoder.decodeBuffer",
            "org/apache/commons/codec/binary/Base64.encodeBase64",
            "org/apache/commons/codec/binary/Base64.encodeBase64String",
            "org/apache/commons/codec/binary/Base64.encodeBase64URLSafe",
            "org/apache/commons/codec/binary/Base64.encodeBase64URLSafeString", "java/util/Base64$Encoder.encode",
            "java/util/Base64$Encoder.encodeToString");
    private static final String MAP_GET_DESCRIPTOR = "(Ljava/lang/Object;)Ljava/lang/Object;";
    private static final Set<String> BUILDERS = Set.of("java/lang/StringBuilder", "java/lang/StringBuffer");
    private static final Set<String> PASS_THROUGH = Set.of("valueOf", "format", "formatted", "join", "trim",
            "strip", "toLowerCase", "toUpperCase", "replace", "replaceAll", "substring", "concat", "repeat");
    private static final Set<String> NON_INJECTABLE = Set.of("java/lang/Long", "java/lang/Integer",
            "java/lang/Short", "java/lang/Byte", "java/lang/Double", "java/lang/Float", "java/lang/Boolean",
            "java/lang/Number", "java/math/BigDecimal", "java/math/BigInteger", "java/util/UUID");

    /**
     * {@code sinkParams} maps a method (dotted owner, name, descriptor) to the declared-parameter indexes that reach the
     * SQL argument of a database call inside it.
     */
    record Result(List<SqlFlow> flows, int skippedMethods, List<CallFlow> callFlows,
            Map<String, Set<Integer>> sinkParams) {
    }

    private static final Map<String, Set<String>> ENVIRONMENT_APIS = Map.of("java/lang/System",
            Set.of("getenv", "getProperty"), "java/util/Properties", Set.of("getProperty"));
    private static final Map<String, Set<String>> DATABASE_APIS = Map.of("java/sql/ResultSet",
            Set.of("getString", "getNString", "getObject"));
    private static final List<String> FRAMEWORK_PREFIXES = List.of("java/", "javax/", "jakarta/", "org/springframework/",
            "org/hibernate/", "kotlin/", "scala/");

    /** The built-in tables plus the rules the user declared; built once per scanner. */
    private final Map<String, Set<String>> sinkTable;
    private final Map<String, Integer> sinkArgumentTable = new java.util.HashMap<>();
    private final Map<String, Set<String>> inputTable;
    private final Map<String, Set<String>> environmentTable;
    private final Map<String, Set<String>> databaseTable;
    private final Set<String> propagatorTable;
    private final Set<String> valuePropagatorTable;

    SqlFlowScanner() {
        this(FlowRules.none());
    }

    SqlFlowScanner(FlowRules rules) {
        sinkTable = copyOf(SINKS);
        inputTable = copyOf(INPUT_APIS);
        environmentTable = copyOf(ENVIRONMENT_APIS);
        databaseTable = copyOf(DATABASE_APIS);
        propagatorTable = new HashSet<>(PROPAGATORS);
        valuePropagatorTable = VALUE_PROPAGATORS;
        for (FlowRules.SinkRule rule : rules.sinks()) {
            sinkTable.computeIfAbsent(rule.owner(), key -> new HashSet<>()).addAll(rule.methods());
            if (rule.argument() != null) {
                for (String method : rule.methods()) {
                    sinkArgumentTable.put(rule.owner() + "." + method, rule.argument());
                }
            }
        }
        for (FlowRules.InputRule rule : rules.inputs()) {
            Map<String, Set<String>> table = switch (rule.kind()) {
                case FlowSource.ENVIRONMENT -> environmentTable;
                case FlowSource.DATABASE -> databaseTable;
                default -> inputTable;
            };
            table.computeIfAbsent(rule.owner(), key -> new HashSet<>()).addAll(rule.methods());
        }
        for (FlowRules.PropagatorRule rule : rules.propagators()) {
            for (String method : rule.methods()) {
                propagatorTable.add(rule.owner() + "." + method);
            }
        }
    }

    private static Map<String, Set<String>> copyOf(Map<String, Set<String>> table) {
        Map<String, Set<String>> copy = new java.util.HashMap<>();
        table.forEach((owner, methods) -> copy.put(owner, new HashSet<>(methods)));
        return copy;
    }

    /** The declared index of the SQL text argument of a database call, or -1 when the call has none. */
    private int sqlArgumentOf(MethodInsnNode call) {
        Integer explicit = sinkArgumentTable.get(call.owner + "." + call.name);
        if (explicit != null) {
            return explicit < Type.getArgumentTypes(call.desc).length ? explicit : -1;
        }
        return sqlArgument(call.desc);
    }

    /**
     * What one class contributes before flows are resolved: return summaries, whether it calls a sink, and how many
     * methods could not be summarised (too large, too deep or over the work limit).
     */
    record Prepared(Map<String, ReturnSummary> summaries, boolean hasSinks, boolean hasOtherSinks, int skipped) {
    }

    /** Bounds the frames one analysis may allocate: instructions times (locals + stack slots). */
    private static boolean tooLarge(MethodNode method) {
        return method.instructions.size() > MAX_INSTRUCTIONS
                || (long) method.instructions.size() * (method.maxLocals + method.maxStack) > MAX_FRAME_SLOTS;
    }

    /** Thrown when one method needs more steps than {@link #MAX_STEPS}; the method is then counted as skipped. */
    private static final class WorkLimitExceeded extends RuntimeException {

        private static final long serialVersionUID = 1L;

        WorkLimitExceeded() {
            super("work limit", null, false, false);
        }
    }

    /** The parser has already read these bytes, so a failure here is reported by the parser as a malformed class. */
    private static ClassNode read(byte[] bytes) {
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, ClassReader.SKIP_FRAMES);
        return node;
    }

    Prepared prepare(byte[] bytes) {
        ClassNode node = read(bytes);
        Map<String, ReturnSummary> summaries = new java.util.TreeMap<>();
        boolean sinks = false;
        boolean others = false;
        int skipped = 0;
        for (MethodNode method : node.methods) {
            sinks |= method.instructions.size() > 0 && hasSqlSink(method);
            others |= method.instructions.size() > 0 && hasOtherSink(method);
            if (!Type.getReturnType(method.desc).getDescriptor().equals("Ljava/lang/String;")
                    || method.instructions.size() == 0) {
                continue;
            }
            if (tooLarge(method)) {
                skipped++;
                continue;
            }
            try {
                ConstantPruner.prune(node.name, method);
                MethodScan scan = new MethodScan(node, method, null, node.name, new ArrayList<>(), Map.of(),
                        Map.of(), new ArrayList<>(), new java.util.HashMap<>(), Map.of());
                ReturnSummary summary = scan.summary();
                if (scan.incomplete) {
                    skipped++;
                } else if (summary != null) {
                    summaries.put(node.name + "." + method.name + method.desc, summary);
                }
            } catch (AnalyzerException | RuntimeException | StackOverflowError e) {
                skipped++;
            }
        }
        return new Prepared(summaries, sinks, others, skipped);
    }

    /** What one class learned in a round, and the methods whose deeper contribution could not be computed. */
    record Resummary(Map<String, ReturnSummary> summaries, Set<String> lost) {
    }

    /**
     * Return summaries of this class computed again with the summaries known so far, so that a method that returns
     * the result of another summarised method is summarised too. Only methods that call something in {@code changed}
     * (the keys learned in the previous round) are analysed again. Each result contains what {@code known} already
     * says about the method, which keeps the summaries growing only. A method that can no longer be analysed once the
     * new summaries are applied, and could be analysed before, is returned in {@code lost}; one that the first pass
     * could not analyse either was counted there and is left out.
     */
    Resummary resummarize(byte[] bytes, Map<String, ReturnSummary> known, Set<String> changed,
            Set<String> requestBound) {
        ClassNode node = read(bytes);
        Map<String, Set<FlowSource>> properties = new java.util.HashMap<>();
        if (requestBound.contains(dotted(node.name))) {
            seedProperties(node, properties);
        }
        Map<String, ReturnSummary> out = new java.util.TreeMap<>();
        Set<String> lost = new java.util.TreeSet<>();
        for (MethodNode method : node.methods) {
            if (!Type.getReturnType(method.desc).getDescriptor().equals("Ljava/lang/String;")
                    || method.instructions.size() == 0 || tooLarge(method)) {
                continue;
            }
            String key = node.name + "." + method.name + method.desc;
            boolean readsProperty = readsAny(method, node.name, properties.keySet());
            if (!callsAny(method, changed) && !readsProperty) {
                continue;
            }
            try {
                ConstantPruner.prune(node.name, method);
            } catch (RuntimeException | StackOverflowError e) {
                continue;
            }
            Attempt attempt = attempt(node, method, known, properties);
            if (attempt.failed()) {
                if (!attempt(node, method, Map.of(), properties).failed()) {
                    lost.add(key);
                }
            } else if (attempt.summary() != null) {
                out.put(key, merge(known.get(key), attempt.summary()));
            }
        }
        return new Resummary(out, lost);
    }

    private record Attempt(ReturnSummary summary, boolean failed) {
    }

    private Attempt attempt(ClassNode node, MethodNode method, Map<String, ReturnSummary> known,
            Map<String, Set<FlowSource>> fields) {
        try {
            MethodScan scan = new MethodScan(node, method, null, node.name, new ArrayList<>(), known, Map.of(),
                    new ArrayList<>(), new java.util.HashMap<>(), fields);
            ReturnSummary summary = scan.summary();
            return new Attempt(summary, scan.incomplete);
        } catch (AnalyzerException | RuntimeException | StackOverflowError e) {
            return new Attempt(null, true);
        }
    }

    /** Whether the method reads one of the fields (keyed by name and descriptor) of its own class. */
    private static boolean readsAny(MethodNode method, String owner, Set<String> fields) {
        for (AbstractInsnNode insn : method.instructions) {
            if (insn instanceof FieldInsnNode field && field.owner.equals(owner)
                    && fields.contains(field.name + ":" + field.desc)) {
                return true;
            }
        }
        return false;
    }

    private static boolean callsAny(MethodNode method, Set<String> keys) {
        for (AbstractInsnNode insn : method.instructions) {
            if (insn instanceof MethodInsnNode call && keys.contains(call.owner + "." + call.name + call.desc)) {
                return true;
            }
        }
        return false;
    }

    static ReturnSummary merge(ReturnSummary old, ReturnSummary added) {
        if (old == null) {
            return added;
        }
        Set<Integer> params = new java.util.TreeSet<>(old.params());
        params.addAll(added.params());
        return new ReturnSummary(params, old.input() || added.input());
    }

    Result scan(byte[] bytes, String entry, Map<String, ReturnSummary> summaries) {
        return scan(bytes, entry, summaries, Set.of());
    }

    /** {@code requestBound} names the classes whose text properties the request framework fills. */
    Result scan(byte[] bytes, String entry, Map<String, ReturnSummary> summaries, Set<String> requestBound) {
        ClassNode node = read(bytes);
        List<SqlFlow> flows = new ArrayList<>();
        int skipped = 0;
        List<CallFlow> callFlows = new ArrayList<>();
        Map<String, Set<Integer>> sinkParams = new java.util.HashMap<>();
        Map<String, Set<FlowSource>> fields = new java.util.HashMap<>();
        if (requestBound.contains(dotted(node.name))) {
            seedProperties(node, fields);
        }
        Map<MethodNode, Map<AbstractInsnNode, Integer>> ordinals = new java.util.IdentityHashMap<>();
        List<MethodNode> usable = new ArrayList<>();
        for (MethodNode method : node.methods) {
            boolean sink = method.instructions.size() > 0 && hasSink(method);
            if (!sink && !(method.instructions.size() > 0 && writesTextField(node, method))) {
                continue;
            }
            if (tooLarge(method)) {
                skipped++;
                continue;
            }
            try {
                ordinals.put(method, ordinalsOf(method));
                ConstantPruner.prune(node.name, method);
                usable.add(method);
            } catch (RuntimeException | StackOverflowError e) {
                skipped++;
            }
        }
        Set<MethodNode> failed = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        skipped += collectFieldSources(node, usable, summaries, fields, failed);
        for (MethodNode method : usable) {
            if (!hasSink(method)) {
                continue;
            }
            try {
                MethodScan scan = new MethodScan(node, method, entry, dotted(node.name), flows, summaries,
                        ordinals.get(method), callFlows, sinkParams, fields);
                scan.run();
                if (scan.incomplete && !failed.contains(method)) {
                    skipped++;
                }
            } catch (AnalyzerException | RuntimeException | StackOverflowError e) {
                if (!failed.contains(method)) {
                    skipped++;
                }
            }
        }
        return new Result(flows, skipped, callFlows, sinkParams);
    }

    private static boolean writesTextField(ClassNode node, MethodNode method) {
        for (AbstractInsnNode insn : method.instructions) {
            if (insn instanceof FieldInsnNode field && isFieldWrite(field) && field.owner.equals(node.name)
                    && field.desc.equals("Ljava/lang/String;")) {
                return true;
            }
        }
        return false;
    }

    private static boolean isFieldWrite(FieldInsnNode field) {
        return field.getOpcode() == Opcodes.PUTFIELD || field.getOpcode() == Opcodes.PUTSTATIC;
    }

    /**
     * Strings that an input, environment or database read stores into a String field of the class itself, repeated
     * until nothing new is learned so that a field copied from another field is followed. Methods that could not
     * be analysed are added to {@code failed}. Returns how many were counted here, plus one when the rounds ran out
     * while the sources were still growing, so that a partial result is signalled.
     */
    /**
     * The text fields a setter stores are filled by the request framework: each is an input of the methods that read it.
     */
    private static void seedProperties(ClassNode node, Map<String, Set<FlowSource>> fields) {
        for (MethodNode method : node.methods) {
            if (!isPropertySetter(method)) {
                continue;
            }
            for (AbstractInsnNode insn : method.instructions) {
                if (insn instanceof FieldInsnNode field && field.getOpcode() == Opcodes.PUTFIELD
                        && field.owner.equals(node.name) && storesParameter(field)) {
                    fields.computeIfAbsent(field.name + ":" + field.desc, key -> new LinkedHashSet<>())
                            .add(new FlowSource(FlowSource.INPUT_API,
                                    "framework property " + dotted(node.name) + "." + field.name));
                }
            }
        }
    }

    /** {@code setX(String)} with an upper-case letter after {@code set}: not {@code setup} or {@code settle}. */
    private static boolean isPropertySetter(MethodNode method) {
        return method.desc.equals("(Ljava/lang/String;)V") && method.name.length() > 3
                && method.name.startsWith("set") && Character.isUpperCase(method.name.charAt(3));
    }

    /** Whether the instruction before the store loads the setter's own parameter ({@code this.x = parameter}). */
    private static boolean storesParameter(FieldInsnNode store) {
        AbstractInsnNode before = store.getPrevious();
        while (before != null && before.getOpcode() < 0) {
            before = before.getPrevious();
        }
        return before instanceof VarInsnNode load && load.getOpcode() == Opcodes.ALOAD && load.var == 1;
    }

    private int collectFieldSources(ClassNode node, List<MethodNode> methods,
            Map<String, ReturnSummary> summaries,
            Map<String, Set<FlowSource>> fields, Set<MethodNode> failed) {
        boolean changed = false;
        for (int round = 0; round < MAX_FIELD_ROUNDS; round++) {
            changed = false;
            for (MethodNode method : methods) {
                if (!writesTextField(node, method)) {
                    continue;
                }
                try {
                    MethodScan scan = new MethodScan(node, method, null, node.name, new ArrayList<>(), summaries,
                            Map.of(), new ArrayList<>(), new java.util.HashMap<>(), fields);
                    changed |= scan.fieldWrites();
                    if (scan.incomplete) {
                        failed.add(method);
                    }
                } catch (AnalyzerException | RuntimeException | StackOverflowError e) {
                    failed.add(method);
                }
            }
            if (!changed) {
                break;
            }
        }
        return failed.size() + (changed ? 1 : 0);
    }

    /** Zero-based index of each real instruction, taken before pruning so that evidence keeps its position. */
    private static Map<AbstractInsnNode, Integer> ordinalsOf(MethodNode method) {
        Map<AbstractInsnNode, Integer> ordinals = new java.util.IdentityHashMap<>();
        int next = 0;
        for (AbstractInsnNode insn : method.instructions) {
            if (insn.getOpcode() >= 0) {
                ordinals.put(insn, next++);
            }
        }
        return ordinals;
    }

    /** A call into the artifact's own code with a string-like argument; it may pass that argument to a database call. */
    private static boolean tracked(MethodInsnNode call) {
        for (String prefix : FRAMEWORK_PREFIXES) {
            if (call.owner.startsWith(prefix)) {
                return false;
            }
        }
        for (Type type : Type.getArgumentTypes(call.desc)) {
            if (injectable(type)) {
                return true;
            }
        }
        return false;
    }

    /** Whether the method calls a destination of any kind or a tracked helper: it has to be scanned. */
    private boolean hasSink(MethodNode method) {
        for (AbstractInsnNode insn : method.instructions) {
            if (insn instanceof MethodInsnNode call && (isSink(call) || tracked(call))) {
                return true;
            }
        }
        return false;
    }

    /** Whether the method calls a database destination or a tracked helper: what decides how a class is retained. */
    private boolean hasSqlSink(MethodNode method) {
        for (AbstractInsnNode insn : method.instructions) {
            if (insn instanceof MethodInsnNode call && (SqlFlow.SQL.equals(familyOf(call)) || tracked(call))) {
                return true;
            }
        }
        return false;
    }

    /** Whether the method calls a file or request destination; SQL destinations are counted by {@link #hasSink}. */
    private boolean hasOtherSink(MethodNode method) {
        for (AbstractInsnNode insn : method.instructions) {
            if (insn instanceof MethodInsnNode call) {
                String family = familyOf(call);
                if (family != null && !family.equals(SqlFlow.SQL)) {
                    return true;
                }
            }
        }
        return false;
    }

    private boolean isSink(MethodInsnNode call) {
        return familyOf(call) != null;
    }

    /** The kind of destination a call is, or null when it is not one. */
    private String familyOf(MethodInsnNode call) {
        Set<String> names = sinkTable.get(call.owner);
        if (names != null && names.contains(call.name) && sqlArgumentOf(call) >= 0) {
            return SqlFlow.SQL;
        }
        String family = OTHER_SINKS.get(call.owner + "." + call.name);
        return family != null && otherIndexes(call, family).length > 0 ? family : null;
    }

    /** Declared indexes of the arguments whose value is the sink: one for SQL and SSRF, every String for paths. */
    private int[] sinkIndexes(MethodInsnNode call, String family) {
        if (family.equals(SqlFlow.SQL)) {
            return new int[] {sqlArgumentOf(call)};
        }
        return otherIndexes(call, family);
    }

    /** Declared indexes of the destination arguments of a call that is not a database call. */
    private static int[] otherIndexes(MethodInsnNode call, String family) {
        Type[] args = Type.getArgumentTypes(call.desc);
        int[] found = new int[args.length];
        int count = 0;
        for (int i = 0; i < args.length; i++) {
            String descriptor = args[i].getDescriptor();
            boolean text = descriptor.equals("Ljava/lang/String;");
            boolean texts = descriptor.equals("[Ljava/lang/String;");
            boolean list = descriptor.equals("Ljava/util/List;");
            if (family.equals(SqlFlow.COMMAND) ? text || texts || list
                    : family.equals(SqlFlow.PATH) ? text || texts : text) {
                found[count++] = i;
            }
        }
        if (call.owner.equals("java/net/URL") && count >= 3) {
            // URL(protocol, host, file) and URL(protocol, host, port, file): the address is the host.
            return new int[] {found[1]};
        }
        boolean everyString = family.equals(SqlFlow.COMMAND)
                || family.equals(SqlFlow.PATH) && !call.owner.equals("java/io/RandomAccessFile");
        return java.util.Arrays.copyOf(found, everyString ? count : Math.min(count, 1));
    }

    /** Key of a method in the destination summaries; SQL keeps the bare key. */
    static String sinkKey(String family, String methodKey) {
        // A semicolon cannot occur in a class name, so a prefixed key never equals a bare one.
        return family.equals(SqlFlow.SQL) ? methodKey : family + ";" + methodKey;
    }

    /** Index among the declared arguments of the first String parameter, or -1. */
    private static int sqlArgument(String desc) {
        Type[] args = Type.getArgumentTypes(desc);
        for (int i = 0; i < args.length; i++) {
            if (args[i].getDescriptor().equals("Ljava/lang/String;")) {
                return i;
            }
        }
        return -1;
    }

    private static boolean injectable(Type type) {
        return switch (type.getSort()) {
            case Type.CHAR -> true;
            case Type.OBJECT -> !NON_INJECTABLE.contains(type.getInternalName());
            case Type.ARRAY -> false;
            default -> false;
        };
    }

    /** One method: frames, producer resolution and the accumulated taint of each sink argument. */
    private final class MethodScan {

        private final ClassNode owner;
        private final MethodNode method;
        private final String entry;
        private final String className;
        private final List<SqlFlow> out;
        private final AbstractInsnNode[] insns;
        private final int[] ordinal;
        private Frame<SourceValue>[] frames;
        private final Type[] paramTypes;
        private final boolean isStatic;
        private final Map<String, ReturnSummary> summaries;
        private final List<CallFlow> callFlows;
        private final Map<String, Set<Integer>> sinkParams;
        /** External sources stored into this class's own String fields, keyed by name and descriptor. */
        private final Map<String, Set<FlowSource>> fields;
        /** One synthetic producer per parameter slot, so that a parameter survives merges with other stores. */
        private final Map<AbstractInsnNode, Integer> parameterMarkers = new java.util.IdentityHashMap<>();
        private final Map<Integer, AbstractInsnNode> markerBySlot = new java.util.HashMap<>();
        private int steps;
        /** For each NEW java/lang/String, the values passed as first constructor argument; built on first use. */
        private Map<Integer, List<SourceValue>> stringInits;
        private Map<Integer, List<Integer>> contentStores;
        private Set<AbstractInsnNode> jumpTargets;
        boolean incomplete;

        MethodScan(ClassNode owner, MethodNode method, String entry, String className, List<SqlFlow> out,
                Map<String, ReturnSummary> summaries, Map<AbstractInsnNode, Integer> ordinals,
                List<CallFlow> callFlows, Map<String, Set<Integer>> sinkParams,
                Map<String, Set<FlowSource>> fields) {
            this.fields = fields;
            this.callFlows = callFlows;
            this.sinkParams = sinkParams;
            this.summaries = summaries;
            this.owner = owner;
            this.method = method;
            this.entry = entry;
            this.className = className;
            this.out = out;
            this.insns = method.instructions.toArray();
            this.ordinal = new int[insns.length];
            for (int i = 0; i < insns.length; i++) {
                ordinal[i] = ordinals.getOrDefault(insns[i], -1);
            }
            this.paramTypes = Type.getArgumentTypes(method.desc);
            this.isStatic = (method.access & Opcodes.ACC_STATIC) != 0;
            int slot = 0;
            if (!isStatic) {
                addMarker(slot++);
            }
            for (Type type : paramTypes) {
                addMarker(slot);
                slot += type.getSize();
            }
        }

        private void addMarker(int slot) {
            AbstractInsnNode marker = new InsnNode(Opcodes.NOP);
            parameterMarkers.put(marker, slot);
            markerBySlot.put(slot, marker);
        }

        /**
         * Frames whose parameter values carry a marker as producer. The default interpreter gives parameters an empty
         * producer set, which a merge with any store makes indistinguishable from that store.
         */
        private Frame<SourceValue>[] analyze() throws AnalyzerException {
            return new Analyzer<>(new SourceInterpreter(Opcodes.ASM9) {
                @Override
                public SourceValue newParameterValue(boolean isInstanceMethod, int local, Type type) {
                    return new SourceValue(type.getSize(), markerBySlot.get(local));
                }
            }).analyze(owner.name, method);
        }

        private void tick() {
            if (++steps > MAX_STEPS) {
                throw new WorkLimitExceeded();
            }
        }

        /** Which parameters and input APIs reach the returned string; null when the method never returns one. */
        ReturnSummary summary() throws AnalyzerException {
            frames = analyze();
            Taint taint = new Taint();
            boolean returns = false;
            for (int i = 0; i < insns.length; i++) {
                if (insns[i].getOpcode() == Opcodes.ARETURN && frames[i] != null) {
                    returns = true;
                    resolve(frames[i].getStack(frames[i].getStackSize() - 1), taint, new HashSet<>(), 0);
                }
            }
            if (!returns || incomplete || (taint.paramIndexes.isEmpty() && !taint.hasExternalSource())) {
                return null;
            }
            return new ReturnSummary(taint.paramIndexes, taint.hasExternalSource());
        }

        /** Records the external sources written to String fields of this class; true when it learned something new. */
        boolean fieldWrites() throws AnalyzerException {
            frames = analyze();
            boolean changed = false;
            for (int i = 0; i < insns.length; i++) {
                if (!(insns[i] instanceof FieldInsnNode field) || !isFieldWrite(field) || frames[i] == null
                        || !field.owner.equals(owner.name) || !field.desc.equals("Ljava/lang/String;")) {
                    continue;
                }
                Taint taint = new Taint();
                resolve(frames[i].getStack(frames[i].getStackSize() - 1), taint, new HashSet<>(), 0);
                for (FlowSource source : taint.sources) {
                    if (source.kind().equals(FlowSource.PARAMETER)) {
                        continue;
                    }
                    String detail = source.detail().contains(" via field ") ? source.detail()
                            : source.detail() + " via field " + field.name;
                    changed |= fields.computeIfAbsent(field.name + ":" + field.desc, key -> new LinkedHashSet<>())
                            .add(new FlowSource(source.kind(), detail));
                }
            }
            return changed;
        }

        void run() throws AnalyzerException {
            frames = analyze();
            String methodKey = className + "." + method.name + method.desc;
            MethodId id = new MethodId(entry, className, method.name, method.desc);
            for (int i = 0; i < insns.length; i++) {
                if (!(insns[i] instanceof MethodInsnNode call) || frames[i] == null) {
                    continue;
                }
                String family = familyOf(call);
                if (family != null) {
                    Taint taint = new Taint();
                    int argCount = Type.getArgumentTypes(call.desc).length;
                    Frame<SourceValue> frame = frames[i];
                    Type[] declared = Type.getArgumentTypes(call.desc);
                    for (int index : sinkIndexes(call, family)) {
                        taint.contents = declared[index].getSort() == Type.ARRAY
                                || declared[index].getDescriptor().equals("Ljava/util/List;");
                        resolve(frame.getStack(frame.getStackSize() - argCount + index), taint, new HashSet<>(), 0);
                    }
                    taint.contents = false;
                    if (!taint.paramIndexes.isEmpty()) {
                        sinkParams.computeIfAbsent(sinkKey(family, methodKey), key -> new java.util.TreeSet<>())
                                .addAll(taint.paramIndexes);
                    }
                    if (!taint.sources.isEmpty()) {
                        String construction = taint.concatenation ? SqlFlow.CONCATENATION : SqlFlow.DIRECT;
                        out.add(new SqlFlow(id, ordinal[i], lineOf(i), dotted(call.owner), call.name, construction,
                                new ArrayList<>(taint.sources), taint.fragments, false, family));
                    }
                } else if (tracked(call)) {
                    callFlowsOf(id, i, call);
                }
            }
        }

        private void callFlowsOf(MethodId id, int index, MethodInsnNode call) {
            if (callFlows.size() >= MAX_CALL_FLOWS_PER_CLASS) {
                incomplete = true;
                return;
            }
            Type[] args = Type.getArgumentTypes(call.desc);
            Frame<SourceValue> frame = frames[index];
            int base = frame.getStackSize() - args.length;
            for (int arg = 0; arg < args.length; arg++) {
                if (!injectable(args[arg])) {
                    continue;
                }
                Taint taint = new Taint();
                resolve(frame.getStack(base + arg), taint, new HashSet<>(), 0);
                if (!taint.sources.isEmpty() || !taint.paramIndexes.isEmpty()) {
                    callFlows.add(new CallFlow(id, ordinal[index], lineOf(index),
                            dotted(call.owner) + "." + call.name + call.desc, dotted(call.owner), call.name, arg,
                            taint.paramIndexes, new ArrayList<>(taint.sources), taint.concatenation,
                            taint.fragments));
                }
            }
        }

        private Integer lineOf(int index) {
            for (int i = index; i >= 0; i--) {
                if (insns[i] instanceof LineNumberNode line) {
                    return line.line;
                }
            }
            return null;
        }

        /** Follows copies (loads, stores, dup, cast) back to the instructions that really produce the value. */
        private void resolve(SourceValue value, Taint taint, Set<Integer> seen, int depth) {
            if (depth > MAX_DEPTH) {
                incomplete = true;
                return;
            }
            for (AbstractInsnNode producer : value.insns) {
                follow(producer, taint, seen, depth + 1);
            }
        }

        private void follow(AbstractInsnNode insn, Taint taint, Set<Integer> seen, int depth) {
            tick();
            Integer parameterSlot = parameterMarkers.get(insn);
            if (parameterSlot != null) {
                parameter(parameterSlot, taint);
                return;
            }
            int index = method.instructions.indexOf(insn);
            if (!seen.add(index) || frames[index] == null) {
                return;
            }
            Frame<SourceValue> frame = frames[index];
            switch (insn.getOpcode()) {
                case Opcodes.ALOAD, Opcodes.ILOAD ->
                        resolve(frame.getLocal(((VarInsnNode) insn).var), taint, seen, depth);
                case Opcodes.ASTORE, Opcodes.ISTORE, Opcodes.DUP, Opcodes.CHECKCAST ->
                        resolve(frame.getStack(frame.getStackSize() - 1), taint, seen, depth);
                default -> produce(insn, index, taint, seen, depth);
            }
        }

        private void parameter(int slot, Taint taint) {
            int cursor = isStatic ? 0 : 1;
            for (int i = 0; i < paramTypes.length; i++) {
                if (cursor == slot) {
                    if (injectable(paramTypes[i]) || (paramTypes[i].getSort() == Type.ARRAY
                            && injectable(paramTypes[i].getElementType()))) {
                        taint.paramIndexes.add(i);
                        taint.sources.add(new FlowSource(FlowSource.PARAMETER,
                                "parameter " + (i + 1) + " " + paramTypes[i].getClassName()));
                    }
                    return;
                }
                cursor += paramTypes[i].getSize();
            }
        }

        private void produce(AbstractInsnNode insn, int index, Taint taint, Set<Integer> seen, int depth) {
            if (insn instanceof LdcInsnNode ldc) {
                if (ldc.cst instanceof String text) {
                    taint.fragment(text);
                }
            } else if (insn instanceof InvokeDynamicInsnNode indy) {
                concatenation(indy, index, taint, seen, depth);
            } else if (insn instanceof MethodInsnNode call) {
                call(call, index, taint, seen, depth);
            } else if (insn instanceof FieldInsnNode field && field.owner.equals(owner.name)
                    && (field.getOpcode() == Opcodes.GETFIELD || field.getOpcode() == Opcodes.GETSTATIC)) {
                Set<FlowSource> stored = fields.get(field.name + ":" + field.desc);
                if (stored != null) {
                    taint.sources.addAll(stored);
                }
            } else if (insn.getOpcode() == Opcodes.AALOAD) {
                Frame<SourceValue> frame = frames[index];
                readContainer(frame.getStack(frame.getStackSize() - 2), taint, seen, depth);
            } else if (insn instanceof TypeInsnNode type && insn.getOpcode() == Opcodes.NEW
                    && type.desc.equals("java/lang/String")) {
                stringFromBytes(index, taint, seen, depth);
            } else if (taint.contents && insn instanceof TypeInsnNode type && (insn.getOpcode() == Opcodes.ANEWARRAY
                    && type.desc.equals("java/lang/String") || insn.getOpcode() == Opcodes.NEW
                    && LIST_CLASSES.contains(type.desc))) {
                contents(index, taint, seen, depth);
            }
        }

        private static boolean isKnownRead(MethodInsnNode call) {
            return KNOWN_READS.contains(call.owner + "." + call.name + call.desc);
        }

        /**
         * Reads one element of a list or map whose whole history is known: built here, one straight stretch of code
         * from the creation to the read, only operations the model knows, never handed to anything else. The element is
         * then exactly the value that was stored there. False when any of that fails, and the read falls back to the
         * origin of the container.
         */
        private boolean knownRead(MethodInsnNode read, int readIndex, Taint taint, Set<Integer> seen, int depth) {
            Frame<SourceValue> at = frames[readIndex];
            int top = at.getStackSize();
            Set<Integer> roots = creationsOf(at.getStack(top - 2), new HashSet<>(), 0);
            if (roots.size() != 1) {
                return false;
            }
            int root = roots.iterator().next();
            String type = ((TypeInsnNode) insns[root]).desc;
            boolean isList = KNOWN_LISTS.contains(type);
            if (!isList && !KNOWN_MAPS.contains(type)) {
                return false;
            }
            Object wanted = isList ? intConstant(at.getStack(top - 1)) : textConstant(at.getStack(top - 1));
            if (wanted == null || !straight(root, readIndex)) {
                return false;
            }
            List<SourceValue> items = new ArrayList<>();
            Map<String, SourceValue> entries = new java.util.HashMap<>();
            for (int i = root + 1; i < readIndex; i++) {
                tick();
                // straight code with a reachable read: every instruction in between has a frame
                if (!applyStore(i, root, isList, items, entries)) {
                    return false;
                }
            }
            SourceValue element = isList ? element(items, (Integer) wanted) : entries.get((String) wanted);
            if (element == null) {
                return false;
            }
            boolean kept = taint.contents;
            taint.contents = false;
            resolve(element, taint, seen, depth);
            taint.contents = kept;
            return true;
        }

        private static SourceValue element(List<SourceValue> items, int index) {
            return index >= 0 && index < items.size() ? items.get(index) : null;
        }

        /**
         * Applies the instruction at {@code i} to the simulated container created at {@code root}. False when the
         * container escapes there or the instruction does something the model does not know.
         */
        private boolean applyStore(int i, int root, boolean isList, List<SourceValue> items,
                Map<String, SourceValue> entries) {
            Frame<SourceValue> frame = frames[i];
            int top = frame.getStackSize();
            int opcode = insns[i].getOpcode();
            if (opcode == Opcodes.PUTFIELD || opcode == Opcodes.PUTSTATIC || opcode == Opcodes.AASTORE) {
                return !creationsOf(frame.getStack(top - 1), new HashSet<>(), 0).contains(root);
            }
            if (insns[i] instanceof InvokeDynamicInsnNode indy) {
                // a lambda or a concatenation that captures the container: it may change it out of sight
                int captured = Type.getArgumentTypes(indy.desc).length;
                for (int k = 0; k < captured; k++) {
                    if (creationsOf(frame.getStack(top - captured + k), new HashSet<>(), 0).contains(root)) {
                        return false;
                    }
                }
                return true;
            }
            if (!(insns[i] instanceof MethodInsnNode call)) {
                return true;
            }
            int argc = Type.getArgumentTypes(call.desc).length;
            for (int k = 0; k < argc; k++) {
                if (creationsOf(frame.getStack(top - argc + k), new HashSet<>(), 0).contains(root)) {
                    return false;
                }
            }
            if (opcode == Opcodes.INVOKESTATIC
                    || !creationsOf(frame.getStack(top - argc - 1), new HashSet<>(), 0).contains(root)) {
                return true;
            }
            if (call.name.equals("<init>")) {
                return call.desc.equals("()V");
            }
            if (HARMLESS_READS.contains(call.name)) {
                return true;
            }
            if (isList && call.name.equals("add") && call.desc.equals("(Ljava/lang/Object;)Z")) {
                items.add(frame.getStack(top - 1));
                return true;
            }
            if (isList && call.name.equals("remove") && call.desc.equals("(I)Ljava/lang/Object;")) {
                Integer at = intConstant(frame.getStack(top - 1));
                if (at == null || element(items, at) == null) {
                    return false;
                }
                items.remove((int) at);
                return true;
            }
            if (!isList && call.name.equals("put") && call.desc.equals("(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;")) {
                String key = textConstant(frame.getStack(top - 2));
                if (key == null) {
                    return false;
                }
                entries.put(key, frame.getStack(top - 1));
                return true;
            }
            return false;
        }

        /** No jump, no switch, no stack shuffling and no label that something jumps to in the stretch from {@code from} to {@code to}. */
        private boolean straight(int from, int to) {
            if (jumpTargets == null) {
                jumpTargets = new HashSet<>();
                for (AbstractInsnNode insn : insns) {
                    tick();
                    if (insn instanceof JumpInsnNode jump) {
                        jumpTargets.add(jump.label);
                    } else if (insn instanceof TableSwitchInsnNode table) {
                        jumpTargets.add(table.dflt);
                        jumpTargets.addAll(table.labels);
                    } else if (insn instanceof LookupSwitchInsnNode lookup) {
                        jumpTargets.add(lookup.dflt);
                        jumpTargets.addAll(lookup.labels);
                    }
                }
                for (TryCatchBlockNode block : method.tryCatchBlocks) {
                    jumpTargets.add(block.handler);
                }
            }
            for (int i = from; i <= to; i++) {
                AbstractInsnNode insn = insns[i];
                if (HIDING_STACK_OPERATIONS.contains(insn.getOpcode())) {
                    return false;
                }
                if (insn instanceof JumpInsnNode || insn instanceof TableSwitchInsnNode || insn instanceof LookupSwitchInsnNode
                        || insn instanceof LabelNode label && jumpTargets.contains(label)) {
                    return false;
                }
            }
            return true;
        }

        private Integer intConstant(SourceValue value) {
            if (value.insns.size() != 1) {
                return null;
            }
            AbstractInsnNode insn = value.insns.iterator().next();
            int opcode = insn.getOpcode();
            if (Integer.compareUnsigned(opcode - Opcodes.ICONST_M1, Opcodes.ICONST_5 - Opcodes.ICONST_M1) <= 0) {
                return opcode - Opcodes.ICONST_0;
            }
            if (insn instanceof IntInsnNode operand && (opcode == Opcodes.BIPUSH || opcode == Opcodes.SIPUSH)) {
                return operand.operand;
            }
            return insn instanceof LdcInsnNode ldc && ldc.cst instanceof Integer number ? number : null;
        }

        private String textConstant(SourceValue value) {
            if (value.insns.size() != 1) {
                return null;
            }
            AbstractInsnNode insn = value.insns.iterator().next();
            return insn instanceof LdcInsnNode ldc && ldc.cst instanceof String text ? text : null;
        }

        /**
         * Reading one element of a container takes the origin of the container as it was before, not what was stored in it:
         * the order of the stores is not known, so a list that holds a safe value and a tainted one would taint every read.
         */
        private void readContainer(SourceValue container, Taint taint, Set<Integer> seen, int depth) {
            boolean kept = taint.contents;
            taint.contents = false;
            resolve(container, taint, seen, depth);
            taint.contents = kept;
        }

        /**
         * What was stored in an array or list created at {@code rootIndex}: the value of every {@code AASTORE} and
         * {@code add} whose container is that array or list. The container is recognised by where it was created,
         * through copies and locals, so a store after the call is counted too.
         */
        private void contents(int rootIndex, Taint taint, Set<Integer> seen, int depth) {
            if (contentStores == null) {
                contentStores = new java.util.HashMap<>();
                for (int i = 0; i < insns.length; i++) {
                    tick();
                    if (frames[i] == null) {
                        continue;
                    }
                    Frame<SourceValue> frame = frames[i];
                    int top = frame.getStackSize();
                    SourceValue container = null;
                    if (insns[i].getOpcode() == Opcodes.AASTORE) {
                        container = frame.getStack(top - 3);
                    } else if (insns[i] instanceof MethodInsnNode call && call.name.equals("add")
                            && call.desc.equals("(Ljava/lang/Object;)Z") && ADD_OWNERS.contains(call.owner)) {
                        container = frame.getStack(top - 2);
                    }
                    if (container != null) {
                        for (int root : creationsOf(container, new HashSet<>(), 0)) {
                            contentStores.computeIfAbsent(root, key -> new ArrayList<>()).add(i);
                        }
                    }
                }
            }
            for (int store : contentStores.getOrDefault(rootIndex, List.of())) {
                Frame<SourceValue> frame = frames[store];
                resolve(frame.getStack(frame.getStackSize() - 1), taint, seen, depth);
            }
        }

        /** Indexes of the {@code ANEWARRAY} and {@code NEW} instructions that can have created the container. */
        private Set<Integer> creationsOf(SourceValue value, Set<Integer> visited, int depth) {
            Set<Integer> found = new HashSet<>();
            tick();
            if (depth > MAX_DEPTH) {
                return found;
            }
            for (AbstractInsnNode producer : value.insns) {
                if (parameterMarkers.containsKey(producer)) {
                    continue;
                }
                int at = method.instructions.indexOf(producer);
                if (frames[at] == null || !visited.add(at)) {
                    continue;
                }
                Frame<SourceValue> frame = frames[at];
                switch (producer.getOpcode()) {
                    case Opcodes.ANEWARRAY, Opcodes.NEW -> found.add(at);
                    case Opcodes.ALOAD ->
                            found.addAll(creationsOf(frame.getLocal(((VarInsnNode) producer).var), visited, depth + 1));
                    case Opcodes.ASTORE, Opcodes.DUP, Opcodes.CHECKCAST -> found.addAll(
                            creationsOf(frame.getStack(frame.getStackSize() - 1), visited, depth + 1));
                    default -> {
                    }
                }
            }
            return found;
        }

        /**
         * The text built by {@code new String(bytes, ...)} comes from its first argument. The first argument of every
         * constructor call is indexed once per method by the {@code NEW} it initialises, so that each visit of a
         * {@code NEW} costs a lookup; the other arguments (charset, offsets) are not values of the text.
         */
        private void stringFromBytes(int newIndex, Taint taint, Set<Integer> seen, int depth) {
            if (stringInits == null) {
                stringInits = new java.util.HashMap<>();
                for (int i = 0; i < insns.length; i++) {
                    tick();
                    if (!(insns[i] instanceof MethodInsnNode call) || frames[i] == null
                            || !call.owner.equals("java/lang/String") || !call.name.equals("<init>")) {
                        continue;
                    }
                    Type[] args = Type.getArgumentTypes(call.desc);
                    if (args.length == 0) {
                        continue;
                    }
                    Frame<SourceValue> frame = frames[i];
                    int top = frame.getStackSize();
                    Set<Integer> receiver = new HashSet<>();
                    collectOrigins(frame.getStack(top - args.length - 1), receiver, new HashSet<>(), 0, Opcodes.NEW,
                            null);
                    for (Integer origin : receiver) {
                        stringInits.computeIfAbsent(origin, key -> new ArrayList<>())
                                .add(frame.getStack(top - args.length));
                    }
                }
            }
            for (SourceValue first : stringInits.getOrDefault(newIndex, List.of())) {
                resolve(first, taint, seen, depth);
            }
        }

        private void concatenation(InvokeDynamicInsnNode indy, int index, Taint taint, Set<Integer> seen,
                int depth) {
            Handle bsm = indy.bsm;
            if (!bsm.getOwner().equals("java/lang/invoke/StringConcatFactory")) {
                return;
            }
            taint.concatenation = true;
            if (indy.bsmArgs.length > 0 && indy.bsmArgs[0] instanceof String recipe) {
                for (String piece : recipe.split("[\u0001\u0002]")) {
                    taint.fragment(piece);
                }
            }
            arguments(Type.getArgumentTypes(indy.desc), index, false, taint, seen, depth);
        }

        /** Resolves the arguments of the call at {@code index}, skipping the receiver and numeric values. */
        private void arguments(Type[] types, int index, boolean hasReceiver, Taint taint, Set<Integer> seen,
                int depth) {
            Frame<SourceValue> frame = frames[index];
            int base = frame.getStackSize() - types.length;
            for (int i = 0; i < types.length; i++) {
                if (injectable(types[i])) {
                    resolve(frame.getStack(base + i), taint, seen, depth);
                } else if (types[i].getSort() == Type.ARRAY) {
                    elements(frame.getStack(base + i), taint, seen, depth);
                }
            }
            if (hasReceiver) {
                resolve(frame.getStack(base - 1), taint, seen, depth);
            }
        }

        private void call(MethodInsnNode call, int index, Taint taint, Set<Integer> seen, int depth) {
            Set<String> environment = environmentTable.get(call.owner);
            if (environment != null && environment.contains(call.name)) {
                taint.sources.add(new FlowSource(FlowSource.ENVIRONMENT, dotted(call.owner) + "." + call.name));
                return;
            }
            Set<String> database = databaseTable.get(call.owner);
            if (database != null && database.contains(call.name)) {
                taint.sources.add(new FlowSource(FlowSource.DATABASE, dotted(call.owner) + "." + call.name));
                return;
            }
            Set<String> inputs = inputTable.get(call.owner);
            if (inputs != null && inputs.contains(call.name)) {
                taint.sources.add(new FlowSource(FlowSource.INPUT_API, dotted(call.owner) + "." + call.name));
                return;
            }
            if (BUILDERS.contains(call.owner) && call.name.equals("toString")) {
                Frame<SourceValue> frame = frames[index];
                builder(builderOrigins(frame.getStack(frame.getStackSize() - 1), new HashSet<>(), 0), taint, seen,
                        depth);
                return;
            }
            if (valuePropagatorTable.contains(call.owner + "." + call.name)) {
                Frame<SourceValue> frame = frames[index];
                int base = frame.getStackSize() - Type.getArgumentTypes(call.desc).length;
                for (int i = 0; i < Type.getArgumentTypes(call.desc).length; i++) {
                    resolve(frame.getStack(base + i), taint, seen, depth);
                }
                return;
            }
            if (isKnownRead(call) && knownRead(call, index, taint, seen, depth)) {
                return;
            }
            if (CONTAINER_READS.contains(call.owner + "." + call.name)
                    || (call.name.equals("get") && call.desc.equals(MAP_GET_DESCRIPTOR)
                            && call.getOpcode() != Opcodes.INVOKESTATIC)) {
                Frame<SourceValue> frame = frames[index];
                readContainer(frame.getStack(frame.getStackSize() - Type.getArgumentTypes(call.desc).length - 1), taint,
                        seen, depth);
                return;
            }
            if (propagatorTable.contains(call.owner + "." + call.name)) {
                arguments(Type.getArgumentTypes(call.desc), index, false, taint, seen, depth);
                return;
            }
            ReturnSummary known = summaries.get(call.owner + "." + call.name + call.desc);
            if (known != null) {
                Type[] args = Type.getArgumentTypes(call.desc);
                Frame<SourceValue> frame = frames[index];
                int base = frame.getStackSize() - args.length;
                for (int param : known.params()) {
                    resolve(frame.getStack(base + param), taint, seen, depth);
                }
                if (known.input()) {
                    taint.sources.add(new FlowSource(FlowSource.INPUT_API,
                            dotted(call.owner) + "." + call.name + " (returns input)"));
                }
                return;
            }
            if (call.owner.equals("java/lang/String") && PASS_THROUGH.contains(call.name)) {
                if (call.name.equals("concat")) {
                    taint.concatenation = true;
                }
                arguments(Type.getArgumentTypes(call.desc), index, call.getOpcode() != Opcodes.INVOKESTATIC, taint,
                        seen, depth);
                return;
            }
        }

        /** Elements stored into an array that is passed as a varargs value, e.g. to String.format. */
        private void elements(SourceValue array, Taint taint, Set<Integer> seen, int depth) {
            Set<Integer> origins = new HashSet<>();
            collectOrigins(array, origins, new HashSet<>(), 0, Opcodes.ANEWARRAY, null);
            if (origins.isEmpty()) {
                return;
            }
            for (int i = 0; i < insns.length; i++) {
                tick();
                if (insns[i].getOpcode() == Opcodes.AASTORE && frames[i] != null) {
                    Frame<SourceValue> frame = frames[i];
                    int top = frame.getStackSize();
                    Set<Integer> target = new HashSet<>();
                    collectOrigins(frame.getStack(top - 3), target, new HashSet<>(), 0, Opcodes.ANEWARRAY, null);
                    if (!disjoint(origins, target)) {
                        resolve(frame.getStack(top - 1), taint, seen, depth);
                    }
                }
            }
        }

        private Set<Integer> builderOrigins(SourceValue value, Set<Integer> seen, int depth) {
            Set<Integer> origins = new HashSet<>();
            collectOrigins(value, origins, seen, depth, Opcodes.NEW, BUILDERS);
            return origins;
        }

        /** Finds the creating instruction (NEW or ANEWARRAY) that a reference value comes from. */
        private void collectOrigins(SourceValue value, Set<Integer> origins, Set<Integer> seen, int depth,
                int creator, Set<String> builderTypes) {
            if (depth > MAX_DEPTH) {
                incomplete = true;
                return;
            }
            for (AbstractInsnNode producer : value.insns) {
                tick();
                if (parameterMarkers.containsKey(producer)) {
                    continue;
                }
                int index = method.instructions.indexOf(producer);
                if (!seen.add(index) || frames[index] == null) {
                    continue;
                }
                Frame<SourceValue> frame = frames[index];
                int opcode = producer.getOpcode();
                if (opcode == creator) {
                    origins.add(index);
                } else if (opcode == Opcodes.ALOAD || opcode == Opcodes.ILOAD) {
                    collectOrigins(frame.getLocal(((VarInsnNode) producer).var), origins, seen, depth + 1, creator,
                            builderTypes);
                } else if (opcode == Opcodes.ASTORE || opcode == Opcodes.DUP || opcode == Opcodes.CHECKCAST) {
                    collectOrigins(frame.getStack(frame.getStackSize() - 1), origins, seen, depth + 1, creator,
                            builderTypes);
                } else if (producer instanceof MethodInsnNode call && builderTypes != null
                        && BUILDERS.contains(call.owner) && !call.name.equals("toString")) {
                    int args = Type.getArgumentTypes(call.desc).length;
                    collectOrigins(frame.getStack(frame.getStackSize() - args - 1), origins, seen, depth + 1,
                            creator, builderTypes);
                }
            }
        }

        private void builder(Set<Integer> origins, Taint taint, Set<Integer> seen, int depth) {
            for (int i = 0; i < insns.length; i++) {
                tick();
                if (!(insns[i] instanceof MethodInsnNode call) || !BUILDERS.contains(call.owner)
                        || frames[i] == null || !isMutator(call)) {
                    continue;
                }
                Type[] args = Type.getArgumentTypes(call.desc);
                Frame<SourceValue> frame = frames[i];
                int top = frame.getStackSize();
                Set<Integer> receiver = builderOrigins(frame.getStack(top - args.length - 1), new HashSet<>(), 0);
                if (disjoint(origins, receiver)) {
                    continue;
                }
                taint.concatenation = true;
                Type last = args.length == 0 ? null : args[args.length - 1];
                if (last != null && injectable(last)) {
                    resolve(frame.getStack(top - 1), taint, seen, depth);
                }
            }
        }

        private static boolean isMutator(MethodInsnNode call) {
            return call.name.equals("append") || call.name.equals("insert") || call.name.equals("<init>");
        }

        private static boolean disjoint(Set<Integer> a, Set<Integer> b) {
            for (Integer item : a) {
                if (b.contains(item)) {
                    return false;
                }
            }
            return true;
        }
    }

    private static String dotted(String internalName) {
        return internalName.replace('/', '.');
    }

    private static final class Taint {

        final Set<FlowSource> sources = new LinkedHashSet<>();
        final List<String> fragments = new ArrayList<>();
        final Set<Integer> paramIndexes = new java.util.TreeSet<>();
        boolean concatenation;
        /** True only while resolving an array or list that is itself the argument of a destination. */
        boolean contents;

        boolean hasExternalSource() {
            for (FlowSource source : sources) {
                if (!source.kind().equals(FlowSource.PARAMETER)) {
                    return true;
                }
            }
            return false;
        }

        void fragment(String text) {
            if (!text.isBlank() && fragments.size() < MAX_FRAGMENTS) {
                fragments.add(text.length() > MAX_FRAGMENT_LENGTH ? text.substring(0, MAX_FRAGMENT_LENGTH) : text);
            }
        }
    }
}

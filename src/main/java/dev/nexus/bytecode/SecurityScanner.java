package dev.nexus.bytecode;

import dev.nexus.domain.MethodId;
import dev.nexus.domain.SecurityObservation;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.IntInsnNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.LineNumberNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.VarInsnNode;
import org.objectweb.asm.tree.analysis.Analyzer;
import org.objectweb.asm.tree.analysis.AnalyzerException;
import org.objectweb.asm.tree.analysis.Frame;
import org.objectweb.asm.tree.analysis.SourceInterpreter;
import org.objectweb.asm.tree.analysis.SourceValue;

/**
 * Reads weak-crypto, weak-random, hard-coded-secret and insecure-cookie patterns from the instructions of a class.
 * An argument counts as constant when some instruction that can have produced it is a constant: a text literal, an
 * int literal, a literal followed by {@code getBytes} or {@code toCharArray}, or a local holding one. A value that
 * may be a constant on one path and something else on another is still reported, because the constant path is in the
 * code. Values read from files, properties, fields or parameters are never constant here. A secret's text is measured and
 * dropped: only its length leaves this class.
 */
final class SecurityScanner {

    static final String WEAK_CRYPTO = "WEAK_CRYPTO";
    static final String WEAK_RANDOM = "WEAK_RANDOM";
    static final String HARDCODED_SECRET = "HARDCODED_SECRET";
    static final String INSECURE_COOKIE = "INSECURE_COOKIE";

    private static final int MAX_DEPTH = 24;
    private static final int MAX_STEPS = 100_000;
    private static final int MAX_OBSERVATIONS = 1_000;
    private static final int MAX_DETAIL = 64;
    private static final Set<String> ASYMMETRIC = Set.of("RSA", "ELGAMAL", "ECIES");
    private static final Set<String> FACTORY_OWNERS = Set.of("javax/crypto/Cipher", "java/security/MessageDigest",
            "javax/crypto/Mac", "javax/crypto/KeyGenerator", "javax/crypto/SecretKeyFactory",
            "java/security/KeyPairGenerator");
    private static final Set<String> WEAK_ALGORITHMS = Set.of("DES", "DESEDE", "3DES", "TRIPLEDES", "RC2", "RC4",
            "ARCFOUR", "BLOWFISH", "MD2", "MD4", "MD5", "SHA-1", "SHA1", "HMACMD5", "PBEWITHMD5ANDDES",
            "PBEWITHMD5ANDTRIPLEDES");
    private static final Set<String> COOKIES = Set.of("javax/servlet/http/Cookie", "jakarta/servlet/http/Cookie");
    private static final Set<String> RANDOM_STATICS = Set.of("java/lang/Math.random",
            "java/util/concurrent/ThreadLocalRandom.current");
    private static final Map<String, Integer> SECRET_ARGUMENT = Map.of(
            "javax/crypto/spec/SecretKeySpec.<init>", 0,
            "javax/crypto/spec/PBEKeySpec.<init>", 0,
            "java/security/KeyStore.load", 1,
            "java/sql/DriverManager.getConnection", 2,
            "java/net/PasswordAuthentication.<init>", 1,
            "javax/security/auth/kerberos/KerberosKey.<init>", 1);

    private SecurityScanner() {
    }

    /** {@code skipped} counts methods that were not read (too large, too much work, not analysable) or findings dropped over the cap. */
    record Scan(List<SecurityObservation> observations, int skipped) {
    }

    private static final class WorkLimitExceeded extends RuntimeException {
        WorkLimitExceeded() {
            super("work limit", null, false, false);
        }
    }

    static Scan scan(byte[] bytes, String entry) {
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, ClassReader.SKIP_FRAMES);
        List<SecurityObservation> found = new ArrayList<>();
        int skipped = 0;
        for (MethodNode method : node.methods) {
            if (method.instructions.size() == 0 || !hasTarget(method)) {
                continue;
            }
            if (method.instructions.size() > SqlFlowScanner.MAX_INSTRUCTIONS || (long) method.instructions.size()
                    * (method.maxLocals + method.maxStack) > SqlFlowScanner.MAX_FRAME_SLOTS) {
                skipped++;
                continue;
            }
            MethodId id = new MethodId(entry, node.name.replace('/', '.'), method.name, method.desc);
            try {
                new MethodScan(node, method, id, found).run();
            } catch (AnalyzerException | RuntimeException e) {
                skipped++;
            }
        }
        int dropped = Math.max(0, found.size() - MAX_OBSERVATIONS);
        return new Scan(dropped == 0 ? found : found.subList(0, MAX_OBSERVATIONS), skipped + dropped);
    }

    private static boolean hasTarget(MethodNode method) {
        for (AbstractInsnNode insn : method.instructions) {
            if (insn instanceof MethodInsnNode call && (FACTORY_OWNERS.contains(call.owner)
                    || call.owner.equals("java/util/Random") || RANDOM_STATICS.contains(call.owner + "." + call.name)
                    || SECRET_ARGUMENT.containsKey(call.owner + "." + call.name) || COOKIES.contains(call.owner))) {
                return true;
            }
        }
        return false;
    }

    private static final class MethodScan {

        private final ClassNode owner;
        private final MethodNode method;
        private final MethodId id;
        private final List<SecurityObservation> out;
        private AbstractInsnNode[] insns;
        private java.util.Map<AbstractInsnNode, Integer> index;
        private Frame<SourceValue>[] frames;
        private int steps;

        MethodScan(ClassNode owner, MethodNode method, MethodId id, List<SecurityObservation> out) {
            this.owner = owner;
            this.method = method;
            this.id = id;
            this.out = out;
        }

        void run() throws AnalyzerException {
            frames = new Analyzer<>(new SourceInterpreter()).analyze(owner.name, method);
            insns = method.instructions.toArray();
            index = new java.util.IdentityHashMap<>();
            int ordinal = 0;
            Integer line = null;
            for (int i = 0; i < insns.length; i++) {
                index.put(insns[i], i);
                if (insns[i] instanceof LineNumberNode number) {
                    line = number.line;
                }
                if (insns[i].getOpcode() < 0) {
                    continue;
                }
                if (insns[i] instanceof MethodInsnNode call && frames[i] != null) {
                    inspect(call, i, ordinal, line);
                }
                ordinal++;
            }
        }

        private void inspect(MethodInsnNode call, int at, int ordinal, Integer line) {
            String key = call.owner + "." + call.name;
            String dotted = call.owner.replace('/', '.');
            if (FACTORY_OWNERS.contains(call.owner) && call.name.equals("getInstance")
                    && call.desc.startsWith("(Ljava/lang/String;")) {
                for (Object algorithm : constants(argument(at, call, 0), 0)) {
                    if (isWeak(call.owner, algorithm.toString())) {
                        add(WEAK_CRYPTO, dotted + ".getInstance " + shortened(algorithm.toString()), -1, ordinal,
                                line);
                    }
                }
            } else if (call.name.equals("<init>") && call.owner.equals("java/util/Random")
                    || RANDOM_STATICS.contains(key)) {
                add(WEAK_RANDOM, dotted + "." + call.name, -1, ordinal, line);
            } else if (SECRET_ARGUMENT.containsKey(key)) {
                int wanted = SECRET_ARGUMENT.get(key);
                if (Type.getArgumentTypes(call.desc).length > wanted) {
                    for (Object value : constants(argument(at, call, wanted), 0)) {
                        if (value instanceof String text && !text.isEmpty()) {
                            add(HARDCODED_SECRET, dotted + "." + call.name, text.length(), ordinal, line);
                            break;
                        }
                    }
                }
            } else if (COOKIES.contains(call.owner) && call.name.equals("setSecure")
                    && constants(argument(at, call, 0), 0).contains(0)) {
                add(INSECURE_COOKIE, dotted + ".setSecure(false)", -1, ordinal, line);
            }
        }

        private static String shortened(String text) {
            return text.length() > MAX_DETAIL ? text.substring(0, MAX_DETAIL) + "..." : text;
        }

        private void add(String kind, String detail, int length, int ordinal, Integer line) {
            out.add(new SecurityObservation(id, ordinal, line, kind, detail, length));
        }

        /** The value of the {@code n}-th declared argument of the call, read from the frame before the call. */
        private SourceValue argument(int at, MethodInsnNode call, int n) {
            Frame<SourceValue> frame = frames[at];
            Type[] types = Type.getArgumentTypes(call.desc);
            int top = frame.getStackSize();
            int slot = top;
            for (int i = types.length - 1; i >= n; i--) {
                slot--;
            }
            return frame.getStack(slot);
        }

        /** Every String or Integer constant that can reach the value on some path; empty when none can. */
        private Set<Object> constants(SourceValue value, int depth) {
            Set<Object> found = new java.util.LinkedHashSet<>();
            if (++steps > MAX_STEPS) {
                throw new WorkLimitExceeded();
            }
            if (depth > MAX_DEPTH) {
                return found;
            }
            for (AbstractInsnNode producer : value.insns) {
                found.addAll(constantsOf(producer, depth + 1));
            }
            return found;
        }

        private Set<Object> constantsOf(AbstractInsnNode producer, int depth) {
            Frame<SourceValue> frame = frames[index.get(producer)];
            switch (producer.getOpcode()) {
                case Opcodes.LDC:
                    Object cst = ((LdcInsnNode) producer).cst;
                    return cst instanceof String || cst instanceof Integer ? Set.of(cst) : Set.of();
                case Opcodes.ICONST_M1, Opcodes.ICONST_0, Opcodes.ICONST_1, Opcodes.ICONST_2, Opcodes.ICONST_3,
                        Opcodes.ICONST_4, Opcodes.ICONST_5:
                    return Set.of(producer.getOpcode() - Opcodes.ICONST_0);
                case Opcodes.BIPUSH, Opcodes.SIPUSH:
                    return Set.of(((IntInsnNode) producer).operand);
                case Opcodes.ALOAD, Opcodes.ILOAD:
                    return constants(frame.getLocal(((VarInsnNode) producer).var), depth);
                case Opcodes.ASTORE, Opcodes.ISTORE, Opcodes.DUP, Opcodes.CHECKCAST:
                    return constants(frame.getStack(frame.getStackSize() - 1), depth);
                case Opcodes.INVOKEVIRTUAL:
                    MethodInsnNode call = (MethodInsnNode) producer;
                    if (call.owner.equals("java/lang/String")
                            && (call.name.equals("getBytes") || call.name.equals("toCharArray"))) {
                        int receiver = frame.getStackSize() - Type.getArgumentTypes(call.desc).length - 1;
                        return constants(frame.getStack(receiver), depth).stream()
                                .filter(String.class::isInstance).collect(java.util.stream.Collectors.toSet());
                    }
                    return Set.of();
                default:
                    return Set.of();
            }
        }
    }

    static boolean isWeak(String owner, String transformation) {
        String[] parts = transformation.trim().toUpperCase(Locale.ROOT).split("/", -1);
        String algorithm = parts[0];
        if (WEAK_ALGORITHMS.contains(algorithm) || algorithm.startsWith("PBEWITHMD5")) {
            return true;
        }
        if (!owner.equals("javax/crypto/Cipher") || ASYMMETRIC.contains(algorithm)) {
            return false;
        }
        return parts.length > 1 ? parts[1].equals("ECB") : algorithm.equals("AES");
    }
}

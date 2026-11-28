package dev.nexus;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.nexus.cli.NexusCli;
import dev.nexus.decompile.DecompileService;
import dev.nexus.decompile.DecompiledClass;
import dev.nexus.decompile.SourceDecompiler;
import dev.nexus.decompile.VineflowerDecompiler;
import dev.nexus.domain.Diagnostic;
import dev.nexus.infrastructure.DiagnosticLog;
import dev.nexus.testing.Fixtures;
import dev.nexus.testing.JarBuilder;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.function.Function;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The optional decompiled view. The real decompiler runs on fixture classes; failures, timeouts and hostile input
 * are driven through a stand-in so that they do not depend on how the library behaves.
 */
class DecompileTest {

    private record Run(int code, String out, String err) {
    }

    @TempDir
    Path temp;

    @Test
    void realDecompilerReconstructsAClassFromItsBytes() {
        VineflowerDecompiler decompiler = new VineflowerDecompiler();

        Map<String, String> sources = decompiler.decompile(
                Map.of("fixtures/simple/Circle", Fixtures.classBytes(Fixtures.CIRCLE)));

        assertEquals(List.of("fixtures.simple.Circle"), List.copyOf(sources.keySet()));
        String source = sources.get("fixtures.simple.Circle");
        assertTrue(source.contains("public class Circle implements Shape, Comparable<Circle>"), source);
        assertTrue(source.contains("public Circle scale(double factor, double offset)"), source);
        assertTrue(source.contains("\"negative radius\""), source);
        assertTrue(decompiler.description().matches("Vineflower \\d+\\.\\d+\\.\\d+"), decompiler.description());
    }

    @Test
    void decompilingNeverInitializesTheClass() throws IOException {
        Path marker = Path.of(System.getProperty("java.io.tmpdir"), "nexus-t13-side-effect.marker");
        Files.deleteIfExists(marker);
        Path jar = Fixtures.write(temp, "boot.jar", Fixtures.bootJar().build());
        Path out = temp.resolve("out");

        Run run = run("decompile", jar.toString(), "--class", "fixtures.hazard.SideEffect", "--out", out.toString());

        assertEquals(0, run.code(), run.err());
        String source = Files.readString(out.resolve("fixtures.hazard.SideEffect.java"), StandardCharsets.UTF_8);
        assertTrue(source.contains("static {"), source);
        assertFalse(Files.exists(marker), "the decompiled class was initialized");
    }

    @Test
    void commandWritesOneFilePerClassWithAHeaderThatSaysWhatItIs() throws IOException {
        Path jar = Fixtures.write(temp, "simple.jar", Fixtures.simpleJar().build());
        Path out = temp.resolve("out");

        Run run = run("decompile", jar.toString(), "--class", "fixtures.simple.Circle", "--class",
                "fixtures.simple.Shape", "--out", out.toString());

        assertEquals(0, run.code(), run.err());
        assertTrue(run.err().contains("nexus: complete: 2 classes decompiled, 0 diagnostics"), run.err());
        Path circle = out.resolve("fixtures.simple.Circle.java");
        assertTrue(run.out().contains(circle.toString()), run.out());
        List<String> lines = Files.readAllLines(circle, StandardCharsets.UTF_8);
        assertTrue(lines.get(0).matches("// Decompiled by nexus \\S+ with Vineflower \\d+\\.\\d+\\.\\d+\\."),
                lines.get(0));
        assertEquals("// Entry: fixtures/simple/Circle.class of simple.jar", lines.get(1));
        assertEquals("// A reconstruction, not the original source. Not redacted: string constants appear as"
                + " stored.", lines.get(2));
        assertTrue(String.join("\n", lines).contains("public class Circle"));
        assertTrue(Files.readString(out.resolve("fixtures.simple.Shape.java")).contains("interface Shape"));
        try (var files = Files.list(out)) {
            assertEquals(2, files.count());
        }
    }

    @Test
    void classInsideABootArchiveIsFoundByItsName() throws IOException {
        Path jar = Fixtures.write(temp, "boot.jar", Fixtures.bootJar().build());
        Path out = temp.resolve("out");

        Run run = run("decompile", jar.toString(), "--class", "fixtures.web.OrderController", "--out",
                out.toString());

        assertEquals(0, run.code(), run.err());
        String source = Files.readString(out.resolve("fixtures.web.OrderController.java"), StandardCharsets.UTF_8);
        assertTrue(source.contains("// Entry: BOOT-INF/classes/fixtures/web/OrderController.class of boot.jar"),
                source);
        assertTrue(source.contains("@RequestMapping"), source);
    }

    @Test
    void nestedClassesAreDecompiledIntoTheFileOfTheirOuterClass() throws IOException {
        Path jar = Fixtures.write(temp, "nested.jar", new JarBuilder().manifest()
                .fixtureClass("", "fixtures/nested/Outer")
                .fixtureClass("", "fixtures/nested/Outer$Item")
                .fixtureClass("", "fixtures/nested/Outer$Part")
                .add("fixtures/nested/notes.txt", "not a class")
                .build());
        Path out = temp.resolve("out");

        Run run = run("decompile", jar.toString(), "--class", "fixtures.nested.Outer", "--out", out.toString());

        assertEquals(0, run.code(), run.err());
        String source = Files.readString(out.resolve("fixtures.nested.Outer.java"), StandardCharsets.UTF_8);
        assertTrue(source.contains("public static final class Item"), source);
        assertTrue(source.contains("public class Part"), source);
        try (var files = Files.list(out)) {
            assertEquals(1, files.count());
        }

        Run nestedOnly = run("decompile", jar.toString(), "--class", "fixtures.nested.Outer$Item", "--out",
                temp.resolve("nested-only").toString());
        assertEquals(3, nestedOnly.code());
        assertTrue(nestedOnly.err().contains("DECOMPILE_CLASS_NOT_FOUND"), nestedOnly.err());
    }

    @Test
    void inputsThatAreNotAReadableArtifactAreRejected() {
        Path out = temp.resolve("out");
        Path text = Fixtures.write(temp, "notes.jar", "plain text".getBytes(StandardCharsets.UTF_8));
        Path circle = Fixtures.write(temp, "Circle.class", Fixtures.classBytes(Fixtures.CIRCLE));
        byte[] broken = Fixtures.classBytes(Fixtures.CIRCLE);
        java.util.Arrays.fill(broken, 12, broken.length, (byte) 0x7F);
        Path brokenClass = Fixtures.write(temp, "Broken.class", broken);
        byte[] jar = Fixtures.simpleJar().build();
        Path truncated = Fixtures.write(temp, "cut.jar", java.util.Arrays.copyOf(jar, 20));

        Run unknown = run("decompile", text.toString(), "--class", "a.B", "--out", out.toString());
        assertEquals(4, unknown.code());
        assertTrue(unknown.err().contains("unrecognized format"), unknown.err());
        Run tooLarge = run("decompile", circle.toString(), "--out", out.toString(), "--max-entry-bytes", "10");
        assertEquals(4, tooLarge.code());
        assertTrue(tooLarge.err().contains("larger than the per-class limit of 10 bytes"), tooLarge.err());
        Run unparsable = run("decompile", brokenClass.toString(), "--out", out.toString());
        assertEquals(4, unparsable.code());
        assertTrue(unparsable.err().contains("class file could not be parsed"), unparsable.err());
        Run cut = run("decompile", truncated.toString(), "--class", "a.B", "--out", out.toString());
        assertEquals(3, cut.code(), cut.err());
        assertTrue(cut.err().contains("ERROR ARCHIVE_TRUNCATED"), cut.err());
        assertTrue(cut.err().contains("ERROR DECOMPILE_CLASS_NOT_FOUND"), cut.err());
        byte[] garbage = new byte[64];
        java.util.Arrays.fill(garbage, (byte) 0xFF);
        System.arraycopy(new byte[] {'P', 'K', 3, 4}, 0, garbage, 0, 4);
        Run unreadable = run("decompile", Fixtures.write(temp, "garbage.jar", garbage).toString(), "--class", "a.B",
                "--out", out.toString());
        assertEquals(4, unreadable.code(), unreadable.err());
        assertTrue(unreadable.err().contains("archive is not readable"), unreadable.err());
        assertFalse(Files.exists(out));
    }

    @Test
    void interruptingTheCallerEndsTheRunWithADiagnostic() throws InterruptedException {
        CountDownLatch release = new CountDownLatch(1);
        CountDownLatch entered = new CountDownLatch(1);
        SourceDecompiler stuck = decompiler(classFiles -> {
            entered.countDown();
            try {
                release.await();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return Map.of();
        });
        DiagnosticLog log = new DiagnosticLog(10);
        List<DecompiledClass> results = new ArrayList<>();
        boolean[] stillInterrupted = new boolean[1];
        Thread caller = new Thread(() -> {
            results.addAll(new DecompileService(stuck, 60_000).decompile(List.of(request("app.A"),
                    request("app.B")), log));
            stillInterrupted[0] = Thread.currentThread().isInterrupted();
        });

        caller.start();
        assertTrue(entered.await(10, java.util.concurrent.TimeUnit.SECONDS));
        caller.interrupt();
        caller.join(10_000);
        release.countDown();

        assertFalse(caller.isAlive());
        assertTrue(stillInterrupted[0], "the interrupt must stay visible to the caller");
        assertEquals(2, results.size());
        assertEquals(List.of("decompilation of class app.A was interrupted", "class app.B was not decompiled"
                + " because an earlier class exceeded the time limit"),
                log.sorted().stream().map(Diagnostic::message).toList());
    }

    @Test
    void singleClassFileNeedsNoClassOption() throws IOException {
        Path file = Fixtures.write(temp, "Circle.class", Fixtures.classBytes(Fixtures.CIRCLE));
        Path out = temp.resolve("out");

        assertEquals(0, run("decompile", file.toString(), "--out", out.toString()).code());
        assertTrue(Files.isRegularFile(out.resolve("fixtures.simple.Circle.java")));

        Run other = run("decompile", file.toString(), "--class", "fixtures.simple.Shape", "--out",
                temp.resolve("other").toString());
        assertEquals(3, other.code());
        assertTrue(other.err().contains("DECOMPILE_CLASS_NOT_FOUND"), other.err());
        assertTrue(other.err().contains("0 classes decompiled"), other.err());
        assertFalse(Files.exists(temp.resolve("other").resolve("fixtures.simple.Circle.java")));

        Path named = temp.resolve("named");
        assertEquals(0, run("decompile", file.toString(), "--class", "fixtures.simple.Circle", "--out",
                named.toString()).code());
        assertTrue(Files.isRegularFile(named.resolve("fixtures.simple.Circle.java")));

        long size = Fixtures.classBytes(Fixtures.CIRCLE).length;
        assertEquals(0, run("decompile", file.toString(), "--out", temp.resolve("at-limit").toString(),
                "--max-entry-bytes", String.valueOf(size)).code());
        assertEquals(4, run("decompile", file.toString(), "--out", temp.resolve("below").toString(),
                "--max-entry-bytes", String.valueOf(size - 1)).code());
    }

    @Test
    void dollarSignThatStartsAClassNameIsPartOfTheName() throws IOException {
        org.objectweb.asm.ClassWriter outer = new org.objectweb.asm.ClassWriter(0);
        outer.visit(org.objectweb.asm.Opcodes.V21, org.objectweb.asm.Opcodes.ACC_PUBLIC, "$Odd", null,
                "java/lang/Object", null);
        outer.visitEnd();
        org.objectweb.asm.ClassWriter packaged = new org.objectweb.asm.ClassWriter(0);
        packaged.visit(org.objectweb.asm.Opcodes.V21, org.objectweb.asm.Opcodes.ACC_PUBLIC, "app/$Gen", null,
                "java/lang/Object", null);
        packaged.visitEnd();
        Path jar = Fixtures.write(temp, "odd.jar", new JarBuilder().manifest().add("$Odd.class", outer.toByteArray())
                .add("app/$Gen.class", packaged.toByteArray()).build());
        Path out = temp.resolve("out");

        Run run = run("decompile", jar.toString(), "--class", "$Odd", "--class", "app.$Gen", "--out",
                out.toString());

        assertEquals(0, run.code(), run.err());
        assertTrue(Files.readString(out.resolve("$Odd.java")).contains("class $Odd"));
        assertTrue(Files.readString(out.resolve("app.$Gen.java")).contains("class $Gen"));
    }

    @Test
    void classThatIsMissingOrDefinedTwiceIsReportedAndTheRestIsStillWritten() {
        byte[] library = new JarBuilder().fixtureClass("", Fixtures.SHAPE).build();
        Path jar = Fixtures.write(temp, "twice.jar", new JarBuilder().manifest()
                .fixtureClass("BOOT-INF/classes/", Fixtures.SHAPE)
                .fixtureClass("BOOT-INF/classes/", Fixtures.CIRCLE)
                .add("BOOT-INF/lib/shapes-1.0.jar", library).build());
        Path out = temp.resolve("out");

        Run run = run("decompile", jar.toString(), "--include-libs", "--class", "fixtures.simple.Shape", "--class",
                "fixtures.simple.Circle", "--class", "fixtures.simple.Missing", "--out", out.toString());

        assertEquals(3, run.code(), run.err());
        assertTrue(run.err().contains("ERROR DECOMPILE_AMBIGUOUS_CLASS"), run.err());
        assertTrue(run.err().contains("ERROR DECOMPILE_CLASS_NOT_FOUND: class fixtures.simple.Missing was not found"),
                run.err());
        assertTrue(run.err().contains("nexus: partial result: 1 classes decompiled, 2 diagnostics"), run.err());
        assertTrue(Files.isRegularFile(out.resolve("fixtures.simple.Circle.java")));
        assertFalse(Files.exists(out.resolve("fixtures.simple.Shape.java")));
    }

    @Test
    void classFileThatIsNotValidBytecodeYieldsADiagnosticAndNoFile() {
        byte[] broken = Fixtures.classBytes(Fixtures.CIRCLE);
        java.util.Arrays.fill(broken, 12, broken.length, (byte) 0x7F);
        Path jar = Fixtures.write(temp, "broken.jar", new JarBuilder().manifest()
                .add("fixtures/simple/Circle.class", broken).build());
        Path out = temp.resolve("out");

        Run run = run("decompile", jar.toString(), "--class", "fixtures.simple.Circle", "--out", out.toString());

        assertEquals(3, run.code(), run.err());
        assertTrue(run.err().contains("ERROR DECOMPILE_FAILED"), run.err());
        assertFalse(Files.exists(out.resolve("fixtures.simple.Circle.java")));
    }

    @Test
    void commandRejectsBadUsageBeforeReadingTheArtifact() throws IOException {
        Path jar = Fixtures.write(temp, "simple.jar", Fixtures.simpleJar().build());
        Path out = temp.resolve("out");
        List<String> tooMany = new ArrayList<>(List.of("decompile", jar.toString(), "--out", out.toString()));
        for (int index = 0; index <= 50; index++) {
            tooMany.add("--class");
            tooMany.add("app.C" + index);
        }

        assertEquals(2, run(tooMany.toArray(String[]::new)).code());
        List<String> atLimit = tooMany.subList(0, tooMany.size() - 2);
        Run fifty = run(atLimit.toArray(String[]::new));
        assertEquals(3, fifty.code(), "fifty classes are accepted and then not found");
        assertTrue(fifty.err().contains("50 diagnostics"), fifty.err());
        for (String seconds : List.of("1", "3600")) {
            assertEquals(3, run("decompile", jar.toString(), "--class", "a.B", "--out",
                    temp.resolve("t" + seconds).toString(), "--decompile-timeout-seconds", seconds).code(), seconds);
        }
        assertEquals(2, run("decompile", jar.toString(), "--class", "../escape", "--out", out.toString()).code());
        assertEquals(2, run("decompile", jar.toString(), "--class", "a..B", "--out", out.toString()).code());
        for (String bad : List.of(".a", "a.", "a/b", "a\\b", "a b", "a:b", "x".repeat(201))) {
            assertEquals(2, run("decompile", jar.toString(), "--class", bad, "--out", out.toString()).code(), bad);
        }
        assertEquals(3, run("decompile", jar.toString(), "--class", "x".repeat(200), "--out",
                temp.resolve("long-name").toString()).code(), "a 200-character name is accepted and not found");
        assertEquals(2, run("decompile", jar.toString(), "--class", "a.B", "--out", out.toString(),
                "--decompile-timeout-seconds", "0").code());
        assertEquals(2, run("decompile", jar.toString(), "--class", "a.B", "--out", out.toString(),
                "--decompile-timeout-seconds", "3601").code());
        Files.createDirectories(out);
        Files.writeString(out.resolve("fixtures.simple.Circle.java"), "keep");
        assertEquals(2, run("decompile", temp.resolve("missing.jar").toString(), "--class", "fixtures.simple.Circle",
                "--out", out.toString()).code());
        assertEquals("keep", Files.readString(out.resolve("fixtures.simple.Circle.java")));
        assertEquals(0, run("decompile", jar.toString(), "--class", "fixtures.simple.Circle", "--out",
                out.toString(), "--overwrite").code());
        assertEquals(4, run("decompile", temp.resolve("missing.jar").toString(), "--class", "a.B", "--out",
                out.toString()).code());
    }

    @Test
    void failureOfTheDecompilerOnOneClassDoesNotStopTheOthers() {
        List<Thread> workers = new ArrayList<>();
        SourceDecompiler flaky = decompiler(classFiles -> {
            synchronized (workers) {
                workers.add(Thread.currentThread());
            }
            if (classFiles.containsKey("app/Bad")) {
                throw new StackOverflowError("deep");
            }
            if (classFiles.containsKey("app/Empty")) {
                return Map.of("app.Other", "class Other {}");
            }
            return Map.of("app.Good", "class Good {}");
        });
        DiagnosticLog log = new DiagnosticLog(10);

        List<DecompiledClass> results = new DecompileService(flaky, 5_000).decompile(List.of(request("app.Bad"),
                request("app.Empty"), request("app.Good")), log);

        assertEquals(List.of("app.Bad", "app.Empty", "app.Good"),
                results.stream().map(DecompiledClass::className).toList());
        assertNull(results.get(0).source());
        assertNull(results.get(1).source());
        assertEquals("class Good {}", results.get(2).source());
        assertEquals("app/Good.class", results.get(2).entry());
        assertEquals(List.of(
                "app/Bad.class the decompiler failed on class app.Bad (StackOverflowError)",
                "app/Empty.class the decompiler produced no text for class app.Empty"),
                log.sorted().stream().map(d -> d.entry() + " " + d.message()).toList());
        assertTrue(log.sorted().stream().allMatch(d -> d.code().equals("DECOMPILE_FAILED")));
        assertTrue(log.hasErrors());
        synchronized (workers) {
            assertEquals(3, workers.size());
            for (Thread worker : workers) {
                assertEquals("nexus-decompile", worker.getName());
                assertTrue(worker.isDaemon(), "a stuck worker must not keep the process alive");
                assertNotSame(Thread.currentThread(), worker);
            }
        }
    }

    @Test
    void workerThreadEndsOnceItsClassIsDone() throws InterruptedException {
        Thread[] worker = new Thread[1];
        SourceDecompiler quick = decompiler(classFiles -> {
            worker[0] = Thread.currentThread();
            return Map.of("app.Good", "class Good {}");
        });

        new DecompileService(quick, 5_000).decompile(List.of(request("app.Good")), new DiagnosticLog(10));

        worker[0].join(5_000);
        assertFalse(worker[0].isAlive(), "the worker pool was left running");
    }

    @Test
    void classThatExceedsTheTimeLimitStopsTheRunAndIsSaid() {
        CountDownLatch release = new CountDownLatch(1);
        List<String> started = new ArrayList<>();
        SourceDecompiler stuck = decompiler(classFiles -> {
            synchronized (started) {
                started.addAll(classFiles.keySet());
            }
            if (classFiles.containsKey("app/Slow")) {
                try {
                    release.await();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
            return Map.of("app.First", "class First {}");
        });
        DiagnosticLog log = new DiagnosticLog(10);

        List<DecompiledClass> results;
        try {
            results = new DecompileService(stuck, 1_500).decompile(List.of(request("app.First"), request("app.Slow"),
                    request("app.Never")), log);
        } finally {
            release.countDown();
        }

        assertEquals("class First {}", results.get(0).source());
        assertNull(results.get(1).source());
        assertNull(results.get(2).source());
        assertEquals(List.of("DECOMPILE_SKIPPED", "DECOMPILE_TIMED_OUT"),
                log.sorted().stream().map(Diagnostic::code).toList());
        assertEquals("class app.Slow was not decompiled within 1500 ms", log.sorted().get(1).message());
        synchronized (started) {
            assertEquals(List.of("app/First", "app/Slow"), started);
        }
    }

    @Test
    void timeoutMustBePositive() {
        SourceDecompiler any = decompiler(classFiles -> Map.of());

        assertThrows(IllegalArgumentException.class, () -> new DecompileService(any, 0));
        assertEquals(List.of(), new DecompileService(any, 1).decompile(List.of(), new DiagnosticLog(1)));
    }

    private static DecompileService.Request request(String className) {
        String internalName = className.replace('.', '/');
        return new DecompileService.Request(className, internalName + ".class", Map.of(internalName, new byte[] {1}));
    }

    private static SourceDecompiler decompiler(Function<Map<String, byte[]>, Map<String, String>> body) {
        return new SourceDecompiler() {
            @Override
            public String description() {
                return "stand-in";
            }

            @Override
            public Map<String, String> decompile(Map<String, byte[]> classFiles) {
                return body.apply(classFiles);
            }
        };
    }

    private static Run run(String... args) {
        StringWriter out = new StringWriter();
        StringWriter err = new StringWriter();
        int code = NexusCli.run(args, new PrintWriter(out), new PrintWriter(err));
        return new Run(code, out.toString(), err.toString());
    }
}

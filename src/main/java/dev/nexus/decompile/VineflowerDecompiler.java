package dev.nexus.decompile;

import dev.nexus.infrastructure.ToolInfo;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.jar.Manifest;
import org.jetbrains.java.decompiler.main.Fernflower;
import org.jetbrains.java.decompiler.main.extern.IContextSource;
import org.jetbrains.java.decompiler.main.extern.IFernflowerLogger;
import org.jetbrains.java.decompiler.main.extern.IFernflowerPreferences;
import org.jetbrains.java.decompiler.main.extern.IResultSaver;

/**
 * Decompiles with Vineflower, entirely in memory: the class bytes come from a map and the text goes back into a
 * map, so the library opens no file of its own. It runs single-threaded, without its per-method time limit (which
 * relies on Thread.stop and no longer works) and without reading the running JDK as context.
 *
 * <p>Vineflower loads its own plug-ins through ServiceLoader, and looks up JDK methods by name through a class
 * loader that only sees the JDK. It never defines a class from the bytes it decompiles.
 */
public final class VineflowerDecompiler implements SourceDecompiler {

    @Override
    public String description() {
        return "Vineflower " + ToolInfo.decompilerVersion();
    }

    @Override
    public Map<String, String> decompile(Map<String, byte[]> classFiles) {
        Map<String, String> sources = new TreeMap<>();
        Map<String, Object> options = new HashMap<>();
        options.put(IFernflowerPreferences.THREADS, "1");
        options.put(IFernflowerPreferences.MAX_PROCESSING_METHOD, "0");
        options.put(IFernflowerPreferences.INCLUDE_JAVA_RUNTIME, "");
        options.put(IFernflowerPreferences.INCLUDE_ENTIRE_CLASSPATH, "0");
        options.put(IFernflowerPreferences.DUMP_BYTECODE_ON_ERROR, "0");
        options.put(IFernflowerPreferences.DUMP_EXCEPTION_ON_ERROR, "0");
        options.put(IFernflowerPreferences.BANNER, "");
        Fernflower engine = new Fernflower(new DiscardingSaver(), options, new SilentLogger());
        try {
            engine.addSource(new MemorySource(classFiles, sources));
            engine.decompileContext();
        } finally {
            engine.clearContext();
        }
        return sources;
    }

    /** Serves the class bytes from memory and collects the decompiled text. */
    private static final class MemorySource implements IContextSource, IContextSource.IOutputSink {

        private final Map<String, byte[]> classFiles;
        private final Map<String, String> sources;

        MemorySource(Map<String, byte[]> classFiles, Map<String, String> sources) {
            this.classFiles = classFiles;
            this.sources = sources;
        }

        @Override
        public String getName() {
            return "nexus";
        }

        @Override
        public Entries getEntries() {
            List<Entry> classes = new ArrayList<>();
            for (String internalName : new TreeMap<>(classFiles).keySet()) {
                classes.add(Entry.atBase(internalName));
            }
            return new Entries(classes, List.of(), List.of());
        }

        @Override
        public InputStream getInputStream(String resource) {
            String internalName = resource.endsWith(CLASS_SUFFIX)
                    ? resource.substring(0, resource.length() - CLASS_SUFFIX.length()) : resource;
            byte[] bytes = classFiles.get(internalName);
            return bytes == null ? null : new ByteArrayInputStream(bytes);
        }

        @Override
        public IOutputSink createOutputSink(IResultSaver saver) {
            return this;
        }

        @Override
        public void begin() {
            // Nothing to prepare: the text is collected in memory.
        }

        @Override
        public void acceptClass(String qualifiedName, String fileName, String content, int[] mapping) {
            if (qualifiedName != null && content != null) {
                sources.put(qualifiedName.replace('/', '.'), content);
            }
        }

        @Override
        public void acceptDirectory(String directory) {
            // Directories are not part of the result.
        }

        @Override
        public void acceptOther(String path) {
            // Only classes are given to the decompiler.
        }

        @Override
        public void close() {
            // Nothing is held open.
        }
    }

    /** Required by the constructor; every result is taken from the output sink instead. */
    private static final class DiscardingSaver implements IResultSaver {

        @Override
        public void saveFolder(String path) {
            // Discarded.
        }

        @Override
        public void copyFile(String source, String path, String entryName) {
            // Discarded.
        }

        @Override
        public void saveClassFile(String path, String qualifiedName, String entryName, String content,
                int[] mapping) {
            // Discarded.
        }

        @Override
        public void createArchive(String path, String archiveName, Manifest manifest) {
            // Discarded.
        }

        @Override
        public void saveDirEntry(String path, String archiveName, String entryName) {
            // Discarded.
        }

        @Override
        public void copyEntry(String source, String path, String archiveName, String entry) {
            // Discarded.
        }

        @Override
        public void saveClassEntry(String path, String archiveName, String qualifiedName, String entryName,
                String content) {
            // Discarded.
        }

        @Override
        public void closeArchive(String path, String archiveName) {
            // Discarded.
        }
    }

    /** The decompiler's messages can quote the analysed class, so none of them is printed. */
    private static final class SilentLogger extends IFernflowerLogger {

        @Override
        public void writeMessage(String message, Severity severity) {
            // Not printed.
        }

        @Override
        public void writeMessage(String message, Severity severity, Throwable t) {
            // Not printed.
        }
    }
}

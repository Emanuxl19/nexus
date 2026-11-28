package dev.nexus;

import static com.tngtech.archunit.base.DescribedPredicate.not;
import static com.tngtech.archunit.core.domain.JavaClass.Predicates.equivalentTo;
import static com.tngtech.archunit.core.domain.JavaClass.Predicates.resideInAPackage;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.library.dependencies.SlicesRuleDefinition.slices;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** Package boundaries of docs/02_ARQUITETURA.md and the "never execute the target" rule, checked on bytecode. */
class ArchitectureTest {

    private static JavaClasses production;

    @BeforeAll
    static void importProductionClasses() {
        production = new ClassFileImporter()
                .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
                .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_JARS)
                .importPackages("dev.nexus");
    }

    @Test
    void theRulesSeeTheProductionCode() {
        assertTrue(production.size() >= 60, "imported only " + production.size() + " classes");
        assertTrue(production.contain("dev.nexus.archive.ArchiveScanner"));
        assertTrue(production.contain("dev.nexus.cli.NexusCli"));
    }

    @Test
    void domainDependsOnNoOtherPackage() {
        noClasses().that().resideInAPackage("dev.nexus.domain..")
                .should().dependOnClassesThat().resideInAnyPackage(
                        "dev.nexus.analysis..", "dev.nexus.application..", "dev.nexus.archive..",
                        "dev.nexus.bytecode..", "dev.nexus.cli..", "dev.nexus.export..",
                        "dev.nexus.infrastructure..")
                .check(production);
    }

    @Test
    void readersDoNotKnowAnalysisOutputOrCli() {
        noClasses().that().resideInAnyPackage("dev.nexus.archive..", "dev.nexus.bytecode..")
                .should().dependOnClassesThat().resideInAnyPackage(
                        "dev.nexus.analysis..", "dev.nexus.application..", "dev.nexus.cli..", "dev.nexus.export..")
                .check(production);
    }

    @Test
    void analysisAndExportDoNotKnowTheirCallers() {
        noClasses().that().resideInAnyPackage("dev.nexus.analysis..", "dev.nexus.export..")
                .should().dependOnClassesThat().resideInAnyPackage("dev.nexus.application..", "dev.nexus.cli..")
                .check(production);
    }

    @Test
    void exportReadsOnlyTheResultModel() {
        noClasses().that().resideInAPackage("dev.nexus.export..")
                .should().dependOnClassesThat().resideInAnyPackage(
                        "dev.nexus.analysis..", "dev.nexus.archive..", "dev.nexus.bytecode..")
                .check(production);
    }

    @Test
    void onlyTheCliDependsOnPicocli() {
        noClasses().that().resideOutsideOfPackage("dev.nexus.cli..")
                .should().dependOnClassesThat().resideInAPackage("picocli..")
                .check(production);
    }

    @Test
    void onlyTheDecompilePackageTouchesTheDecompilerLibrary() {
        noClasses().that().resideOutsideOfPackage("dev.nexus.decompile..")
                .should().dependOnClassesThat().resideInAnyPackage("org.jetbrains.java.decompiler..",
                        "org.vineflower..")
                .check(production);
    }

    @Test
    void theAnalysisNeverReachesTheDecompiler() {
        noClasses().that().resideInAnyPackage("dev.nexus.analysis..", "dev.nexus.application..",
                "dev.nexus.archive..", "dev.nexus.bytecode..", "dev.nexus.domain..", "dev.nexus.export..",
                "dev.nexus.infrastructure..")
                .should().dependOnClassesThat().resideInAPackage("dev.nexus.decompile..")
                .check(production);
    }

    @Test
    void theDecompilePackageKnowsOnlyInfrastructure() {
        noClasses().that().resideInAPackage("dev.nexus.decompile..")
                .should().dependOnClassesThat().resideInAnyPackage("dev.nexus.analysis..",
                        "dev.nexus.application..", "dev.nexus.archive..", "dev.nexus.bytecode..",
                        "dev.nexus.cli..", "dev.nexus.export..")
                .check(production);
    }

    @Test
    void packagesAreFreeOfCycles() {
        slices().matching("dev.nexus.(*)..").should().beFreeOfCycles().check(production);
    }

    @Test
    void nothingCanLoadRunOrDeserializeAnalyzedContent() {
        noClasses().should().dependOnClassesThat().haveFullyQualifiedName("java.lang.ClassLoader")
                .orShould().dependOnClassesThat().areAssignableTo(ClassLoader.class)
                .orShould().dependOnClassesThat().haveFullyQualifiedName("java.io.ObjectInputStream")
                .orShould().dependOnClassesThat().haveFullyQualifiedName("java.lang.ProcessBuilder")
                .orShould().dependOnClassesThat().haveFullyQualifiedName("java.lang.Runtime")
                .orShould().dependOnClassesThat().haveFullyQualifiedName("java.lang.invoke.MethodHandles$Lookup")
                // java.lang.reflect.Array only reads primitive arrays that ASM hands over as annotation values.
                .orShould().dependOnClassesThat(
                        resideInAPackage("java.lang.reflect..").and(not(equivalentTo(java.lang.reflect.Array.class))))
                .orShould().dependOnClassesThat().resideInAnyPackage("java.net..", "javax.script..", "java.rmi..")
                .orShould().callMethod(Class.class, "forName", String.class)
                .check(production);
    }
}

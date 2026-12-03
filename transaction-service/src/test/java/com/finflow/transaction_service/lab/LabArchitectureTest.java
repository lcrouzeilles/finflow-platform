package com.finflow.transaction_service.lab;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

/**
 * The lab wraps production code; production code never knows the lab
 * exists. Removing the lab package must leave a working service.
 */
@AnalyzeClasses(
        packages = "com.finflow.transaction_service",
        importOptions = ImportOption.DoNotIncludeTests.class
)
class LabArchitectureTest {

    @ArchTest
    static final ArchRule productionCodeDoesNotDependOnTheLab =
            noClasses().that().resideOutsideOfPackage("..lab..")
                    .should().dependOnClassesThat().resideInAPackage("..lab..")
                    .because("broken variants must only be reachable through lab-profile beans");
}

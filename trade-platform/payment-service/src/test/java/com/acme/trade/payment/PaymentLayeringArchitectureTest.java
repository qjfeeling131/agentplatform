package com.acme.trade.payment;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

/**
 * 六边形分层校验：Domain 不得依赖 Spring/JDBC/渠道 SDK，Interfaces 不得依赖 Infrastructure。
 */
@AnalyzeClasses(packages = "com.acme.trade.payment", importOptions = ImportOption.DoNotIncludeTests.class)
class PaymentLayeringArchitectureTest {

    @ArchTest
    static final ArchRule domain_should_not_depend_on_frameworks = noClasses()
            .that().resideInAPackage("..domain..")
            .should().dependOnClassesThat().resideInAnyPackage(
                    "org.springframework..",
                    "jakarta.persistence..",
                    "java.sql..",
                    "javax.sql..",
                    "com.fasterxml.jackson..");

    @ArchTest
    static final ArchRule domain_should_not_depend_on_outer_layers = noClasses()
            .that().resideInAPackage("..domain..")
            .should().dependOnClassesThat().resideInAnyPackage(
                    "..payment.application..",
                    "..payment.interfaces..",
                    "..payment.infrastructure..");

    @ArchTest
    static final ArchRule application_should_not_depend_on_interfaces = noClasses()
            .that().resideInAPackage("..application..")
            .should().dependOnClassesThat().resideInAnyPackage("..interfaces..");

    @ArchTest
    static final ArchRule interfaces_should_not_depend_on_infrastructure = noClasses()
            .that().resideInAPackage("..interfaces..")
            .should().dependOnClassesThat().resideInAnyPackage("..infrastructure..");
}

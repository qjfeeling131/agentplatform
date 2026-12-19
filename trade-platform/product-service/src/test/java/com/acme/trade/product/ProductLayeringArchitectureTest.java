package com.acme.trade.product;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

/**
 * 六边形分层校验：Domain 不得依赖框架/Jackson/JDBC 与外层；Application 不得依赖 Interfaces；
 * Interfaces 不得依赖 Infrastructure。
 */
@AnalyzeClasses(packages = "com.acme.trade.product", importOptions = ImportOption.DoNotIncludeTests.class)
class ProductLayeringArchitectureTest {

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
                    "..product.application..",
                    "..product.interfaces..",
                    "..product.infrastructure..");

    @ArchTest
    static final ArchRule application_should_not_depend_on_interfaces = noClasses()
            .that().resideInAPackage("..application..")
            .should().dependOnClassesThat().resideInAnyPackage("..interfaces..");

    @ArchTest
    static final ArchRule interfaces_should_not_depend_on_infrastructure = noClasses()
            .that().resideInAPackage("..interfaces..")
            .should().dependOnClassesThat().resideInAnyPackage("..infrastructure..");
}

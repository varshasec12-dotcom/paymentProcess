package com.bank.payments.assistant;

import com.bank.payments.assistant.data.PayeeLabels;
import com.bank.payments.exception.GlobalExceptionHandler;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import org.junit.jupiter.api.Test;

import static com.tngtech.archunit.base.DescribedPredicate.not;
import static com.tngtech.archunit.core.domain.JavaClass.Predicates.equivalentTo;
import static com.tngtech.archunit.core.domain.JavaClass.Predicates.resideInAPackage;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

// Keeps the assistant separate from the banking code, and banking data away from the AI tools
class AssistantArchitectureTest {

    private static final String BANKING = "com.bank.payments.";
    private static final String ASSISTANT = "com.bank.payments.assistant.";

    private static final JavaClasses CLASSES = new ClassFileImporter()
            .withImportOption(new ImportOption.DoNotIncludeTests())
            .importPackages("com.bank.payments");

    @Test
    void apiUsesOnlyTheService() {
        noClasses().that().resideInAPackage(ASSISTANT + "api..")
                .should().dependOnClassesThat().resideInAnyPackage(ASSISTANT + "tools..", ASSISTANT + "data..",
                        ASSISTANT + "help..", ASSISTANT + "config..", ASSISTANT + "exception..")
                .check(CLASSES);
    }

    // Phase 1b: the service creates each question's PayeeLabels, so that one data class is allowed
    @Test
    void serviceDoesNotReadDataDirectly() {
        noClasses().that().resideInAPackage(ASSISTANT + "service..")
                .should().dependOnClassesThat(resideInAPackage(ASSISTANT + "data..")
                        .and(not(equivalentTo(PayeeLabels.class))))
                .check(CLASSES);
        noClasses().that().resideInAPackage(ASSISTANT + "service..")
                .should().dependOnClassesThat().resideInAnyPackage(ASSISTANT + "help..", ASSISTANT + "api..")
                .check(CLASSES);
    }

    @Test
    void toolsUseNoOtherPartOfTheAppThanDataAndHelp() {
        noClasses().that().resideInAPackage(ASSISTANT + "tools..")
                .should().dependOnClassesThat().resideInAnyPackage(ASSISTANT + "api..", ASSISTANT + "service..",
                        ASSISTANT + "config..", BANKING + "model..", BANKING + "repository..", BANKING + "service..",
                        BANKING + "dto..")
                .check(CLASSES);
    }

    @Test
    void helpHoldsNoCustomerData() {
        noClasses().that().resideInAPackage(ASSISTANT + "help..")
                .should().dependOnClassesThat().resideInAnyPackage(ASSISTANT + "data..", ASSISTANT + "tools..",
                        BANKING + "model..", BANKING + "repository..", BANKING + "service..")
                .check(CLASSES);
    }

    @Test
    void onlyTheDataPackageReadsBankingData() {
        noClasses().that().resideInAPackage("com.bank.payments.assistant..")
                .and().resideOutsideOfPackage(ASSISTANT + "data..")
                .should().dependOnClassesThat().resideInAnyPackage(BANKING + "service..", BANKING + "repository..")
                .check(CLASSES);
    }

    @Test
    void bankingCodeDoesNotDependOnTheAssistant() {
        noClasses().that().resideOutsideOfPackage("com.bank.payments.assistant..")
                .and().doNotBelongToAnyOf(GlobalExceptionHandler.class)
                .should().dependOnClassesThat().resideInAPackage("com.bank.payments.assistant..")
                .check(CLASSES);
    }
}

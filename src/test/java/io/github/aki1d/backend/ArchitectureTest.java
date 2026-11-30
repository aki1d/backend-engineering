package io.github.aki1d.backend;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.library.dependencies.SlicesRuleDefinition.slices;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

/**
 * Module boundaries of the modular monolith, checked on every build. Without these rules the
 * package structure is only a convention, and conventions erode one convenient import at a time.
 */
@AnalyzeClasses(
    packages = "io.github.aki1d.backend",
    importOptions = ImportOption.DoNotIncludeTests.class)
class ArchitectureTest {

  private static final String ROOT = "io.github.aki1d.backend.";

  @ArchTest
  private final ArchRule modulesHaveNoCycles =
      slices().matching(ROOT + "(*)..").should().beFreeOfCycles();

  @ArchTest
  private final ArchRule sharedKernelDependsOnNoFeatureModule =
      noClasses()
          .that()
          .resideInAPackage(ROOT + "shared..")
          .should()
          .dependOnClassesThat()
          .resideInAnyPackage(
              ROOT + "auth..",
              ROOT + "catalog..",
              ROOT + "orders..",
              ROOT + "outbox..",
              ROOT + "notifications..",
              ROOT + "jobs..",
              ROOT + "payments..",
              ROOT + "files..",
              ROOT + "ratelimit..");

  /**
   * Notifications consume the published event contract, never the orders code. This keeps the
   * consumer extractable into its own service.
   */
  @ArchTest
  private final ArchRule notificationsDoNotDependOnOrders =
      noClasses()
          .that()
          .resideInAPackage(ROOT + "notifications..")
          .should()
          .dependOnClassesThat()
          .resideInAPackage(ROOT + "orders..");

  /** The generic infrastructure modules know nothing about the business modules using them. */
  @ArchTest
  private final ArchRule infrastructureModulesStayGeneric =
      noClasses()
          .that()
          .resideInAnyPackage(ROOT + "jobs..", ROOT + "outbox..", ROOT + "ratelimit..")
          .should()
          .dependOnClassesThat()
          .resideInAnyPackage(
              ROOT + "orders..", ROOT + "catalog..", ROOT + "notifications..", ROOT + "auth..");

  /** Other modules go through a module's services, never straight to its tables. */
  @ArchTest
  private final ArchRule repositoriesAreUsedOnlyInsideTheirModule =
      noClasses()
          .that()
          .resideOutsideOfPackages(ROOT + "catalog..")
          .should()
          .dependOnClassesThat()
          .haveSimpleName("ProductRepository")
          .because("stock changes must go through StockReservations");

  @ArchTest
  private final ArchRule controllersAreNotUsedByOtherCode =
      noClasses()
          .that()
          .haveSimpleNameNotEndingWith("Controller")
          .should()
          .dependOnClassesThat()
          .haveSimpleNameEndingWith("Controller");
}

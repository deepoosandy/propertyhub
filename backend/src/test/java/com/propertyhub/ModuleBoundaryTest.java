package com.propertyhub;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.library.dependencies.SlicesRuleDefinition.slices;

import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.lang.ArchCondition;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.lang.ConditionEvents;
import com.tngtech.archunit.lang.SimpleConditionEvent;
import com.tngtech.archunit.lang.syntax.ArchRuleDefinition;
import jakarta.persistence.Entity;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** Enforces the module boundary rules from backend/CLAUDE.md. */
class ModuleBoundaryTest {

  private static final String ROOT = "com.propertyhub";
  private static final List<String> MODULES =
      List.of(
          "identity",
          "location",
          "media",
          "listing",
          "crm",
          "subscription",
          "moderation",
          "notification");

  private static JavaClasses classes;

  @BeforeAll
  static void importClasses() {
    classes =
        new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
            .importPackages(ROOT);
  }

  @Test
  void modulesOnlyUseOwnPackagesSharedAndOtherModulesApi() {
    ArchRule rule =
        ArchRuleDefinition.classes()
            .that()
            .resideInAPackage(ROOT + "..")
            .should(onlyDependOnOwnModuleSharedOrForeignApi())
            .allowEmptyShould(true);
    rule.check(classes);
  }

  /** A module's api must be usable without its internals (application, domain, web). */
  @Test
  void apiPackagesDoNotExposeTheirModuleInternals() {
    ArchRuleDefinition.classes()
        .that()
        .resideInAPackage(ROOT + ".*.api..")
        .should(
            new ArchCondition<>("only depend on own api, shared or other modules' api") {
              @Override
              public void check(JavaClass origin, ConditionEvents events) {
                Optional<String> module = moduleOf(origin);
                if (module.isEmpty()) {
                  return;
                }
                origin
                    .getDirectDependenciesFromSelf()
                    .forEach(dependency -> {
                      JavaClass target = dependency.getTargetClass();
                      if (moduleOf(target).equals(module)
                          && !isApiPackage(target.getPackageName(), module.get())) {
                        events.add(
                            SimpleConditionEvent.violated(dependency, dependency.getDescription()));
                      }
                    });
              }
            })
        .allowEmptyShould(true)
        .check(classes);
  }

  @Test
  void sharedDoesNotDependOnBusinessModules() {
    String[] modulePackages =
        MODULES.stream().map(m -> ROOT + "." + m + "..").toArray(String[]::new);
    noClasses()
        .that()
        .resideInAPackage(ROOT + ".shared..")
        .should()
        .dependOnClassesThat()
        .resideInAnyPackage(modulePackages)
        .allowEmptyShould(true)
        .check(classes);
  }

  @Test
  void modulesAreFreeOfCycles() {
    slices()
        .matching(ROOT + ".(*)..")
        .that(
            new DescribedPredicate<>("are business modules") {
              @Override
              public boolean test(com.tngtech.archunit.library.dependencies.Slice slice) {
                return MODULES.contains(slice.getNamePart(1));
              }
            })
        .should()
        .beFreeOfCycles()
        .allowEmptyShould(true)
        .check(classes);
  }

  @Test
  void entitiesDoNotReferenceEntitiesOfOtherModules() {
    ArchRuleDefinition.classes()
        .that()
        .areAnnotatedWith(Entity.class)
        .should(
            new ArchCondition<>("not have fields typed with another module's entity") {
              @Override
              public void check(JavaClass entity, ConditionEvents events) {
                Optional<String> own = moduleOf(entity);
                entity.getAllFields().stream()
                    .filter(f -> f.getOwner().equals(entity))
                    .forEach(f -> {
                      JavaClass type = f.getRawType();
                      if (type.isAnnotatedWith(Entity.class) && !moduleOf(type).equals(own)) {
                        events.add(
                            SimpleConditionEvent.violated(
                                f, f.getFullName() + " references foreign entity"));
                      }
                    });
              }
            })
        .allowEmptyShould(true)
        .check(classes);
  }

  private static ArchCondition<JavaClass> onlyDependOnOwnModuleSharedOrForeignApi() {
    return new ArchCondition<>("only depend on own module, shared or other modules' api") {
      @Override
      public void check(JavaClass origin, ConditionEvents events) {
        Optional<String> originModule = moduleOf(origin);
        origin
            .getDirectDependenciesFromSelf()
            .forEach(dependency -> {
              JavaClass target = dependency.getTargetClass();
              Optional<String> targetModule = moduleOf(target);
              if (originModule.isEmpty()
                  || targetModule.isEmpty()
                  || targetModule.equals(originModule)) {
                return;
              }
              boolean toApi = isApiPackage(target.getPackageName(), targetModule.get());
              if (!toApi) {
                events.add(SimpleConditionEvent.violated(dependency, dependency.getDescription()));
              }
            });
      }
    };
  }

  private static Optional<String> moduleOf(JavaClass javaClass) {
    String pkg = javaClass.getPackageName();
    if (!pkg.startsWith(ROOT + ".")) {
      return Optional.empty();
    }
    String first = pkg.substring(ROOT.length() + 1).split("\\.")[0];
    return MODULES.contains(first) ? Optional.of(first) : Optional.empty();
  }

  /** True for `com.propertyhub.<module>.api` and its sub-packages (not e.g. `.apix`). */
  private static boolean isApiPackage(String pkg, String module) {
    String api = ROOT + "." + module + ".api";
    return pkg.equals(api) || pkg.startsWith(api + ".");
  }
}

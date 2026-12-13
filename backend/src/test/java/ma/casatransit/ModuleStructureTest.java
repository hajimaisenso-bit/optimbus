package ma.casatransit;
import org.junit.jupiter.api.Test;
import org.springframework.modulith.core.ApplicationModules;
class ModuleStructureTest {
    @Test void verifyModules() { ApplicationModules.of(CasaTransitApplication.class).verify(); }
}

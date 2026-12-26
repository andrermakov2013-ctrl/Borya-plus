package dev.boryaplus.compat;

import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;

import static org.junit.jupiter.api.Assertions.*;

class SophisticatedBackpackAdapterTest {
    public interface PublicCapabilityApi {
        String readValue();
    }

    public interface ExtendedPublicCapabilityApi extends PublicCapabilityApi { }

    static final class PackagePrivateCapability implements PublicCapabilityApi {
        @Override
        public String readValue() {
            return "accessible";
        }
    }

    @Test
    void resolvesMethodFromPublicInterfaceInsteadOfPackagePrivateImplementation() throws Exception {
        Method method = SophisticatedBackpackAdapter.findPublicApiMethod(
                PackagePrivateCapability.class, "readValue", new Class<?>[0]);

        assertNotNull(method);
        assertEquals(PublicCapabilityApi.class, method.getDeclaringClass());
        assertEquals("accessible", method.invoke(new PackagePrivateCapability()));
    }

    @Test
    void resolvesInheritedPublicInterfaceMethods() throws Exception {
        class ExtendedCapability implements ExtendedPublicCapabilityApi {
            @Override
            public String readValue() {
                return "inherited";
            }
        }

        Method method = SophisticatedBackpackAdapter.findPublicApiMethod(
                ExtendedCapability.class, "readValue", new Class<?>[0]);

        assertNotNull(method);
        assertEquals("inherited", method.invoke(new ExtendedCapability()));
    }

    @Test
    void returnsNullForMissingApiMethod() {
        assertNull(SophisticatedBackpackAdapter.findPublicApiMethod(
                PackagePrivateCapability.class, "missing", new Class<?>[0]));
    }
}

package dev.boryaplus.compat;

import org.junit.jupiter.api.Test;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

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
    void snapshotReturnsDefensiveCopiesOfMutableStacks() {
        ItemStack original = new ItemStack(Items.STONE, 4);
        SophisticatedBackpackAdapter.Snapshot snapshot = new SophisticatedBackpackAdapter.Snapshot(
                null, java.util.List.of(original), java.util.List.of(), 0, 0,
                java.util.List.of(), new SophisticatedBackpackAdapter.EnergyAmount(0, 0));

        original.setCount(1);
        assertEquals(4, snapshot.contents().getFirst().getCount());

        ItemStack exposed = snapshot.contents().getFirst();
        exposed.setCount(2);
        assertEquals(4, snapshot.contents().getFirst().getCount());
    }

    @Test
    void returnsNullForMissingApiMethod() {
        assertNull(SophisticatedBackpackAdapter.findPublicApiMethod(
                PackagePrivateCapability.class, "missing", new Class<?>[0]));
    }
}

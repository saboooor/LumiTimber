package ca.saboor.lumitimber;

import org.bukkit.Material;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.Damageable;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ToolProtectionTest {
    private final BlockBreakEvent event = mock(BlockBreakEvent.class);
    private final ItemStack tool = mock(ItemStack.class);
    private final Damageable meta = mock(Damageable.class);

    @Test
    void cancelsVanillaBreakOnLastPointOfCustomDurability() {
        when(tool.getItemMeta()).thenReturn(meta);
        when(meta.hasMaxDamage()).thenReturn(true);
        when(meta.getMaxDamage()).thenReturn(100);
        when(meta.getDamage()).thenReturn(99);
        assertTrue(LumiTimberPlugin.protectTool(event, tool, 1));
        verify(event).setCancelled(true);
        verify(tool, never()).getType();
    }

    @Test
    void usesMaterialDurabilityAndStillAllowsSafeSingleBlockChops() {
        Material material = mock(Material.class);
        when(tool.getType()).thenReturn(material);
        when(material.getMaxDurability()).thenReturn((short) 59);
        when(tool.getItemMeta()).thenReturn(meta);
        when(meta.getDamage()).thenReturn(55);
        assertTrue(LumiTimberPlugin.protectTool(event, tool, 4));
        assertFalse(LumiTimberPlugin.protectTool(event, tool, 3));
        verifyNoInteractions(event);
    }

    @Test
    void ignoresEmptyHandsAndUnbreakableItems() {
        assertFalse(LumiTimberPlugin.protectTool(event, tool, 6));
        when(tool.getItemMeta()).thenReturn(meta);
        when(meta.isUnbreakable()).thenReturn(true);
        assertFalse(LumiTimberPlugin.protectTool(event, tool, 6));
        verifyNoInteractions(event);
    }
}

package io.github.sotadevop.storyquest.mixin;

import java.util.BitSet;
import net.minecraft.client.gui.components.toasts.ToastManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * Read-only access to which toast slots are in use, so the quest tracker can move below them.
 * Each slot is one 32 pixel row at the top right; a bit is set while a toast occupies that row.
 * An accessor only reads the field, it changes nothing in how toasts work.
 */
@Mixin(ToastManager.class)
public interface ToastManagerAccessor {

	@Accessor("occupiedSlots")
	BitSet storyquest$getOccupiedSlots();
}

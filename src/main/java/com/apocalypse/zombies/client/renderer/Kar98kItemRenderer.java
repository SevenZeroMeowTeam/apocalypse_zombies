package com.apocalypse.zombies.client.renderer;

import com.apocalypse.zombies.client.model.Kar98kGeoModel;
import com.apocalypse.zombies.item.Kar98kItem;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import software.bernie.geckolib.core.animatable.model.CoreGeoBone;
import software.bernie.geckolib.renderer.GeoItemRenderer;

/**
 * Draws the Kar98k from its GeckoLib model in every display context.
 *
 * <p>Forge applies the model's {@code display} block before this renderer runs, so the rifle is the right
 * size in the hand. The hold pose itself belongs to the first-person pass ({@code WeaponHandGrip}), which
 * keeps gun and arms on one transform. After {@code super.renderByItem} the bones hold this frame's clip
 * values, so the {@code move} and {@code bolt} chains are handed to {@link Kar98kGeoModel#capture} for the
 * arms to read.</p>
 */
public class Kar98kItemRenderer extends GeoItemRenderer<Kar98kItem> {

    /**
     * The bone the clips animate; everything else hangs off it, so a hand target transformed by its chain ends
     * up wherever the gun is.
     */
    private static final String MOVE_BONE = "move";

    /** The bolt — its live pose is what the right hand is put on while the clip works the handle. */
    private static final String BOLT_BONE = "bolt";

    public Kar98kItemRenderer() {
        super(new Kar98kGeoModel());
    }

    @Override
    public void renderByItem(ItemStack stack, ItemDisplayContext displayContext, PoseStack poseStack,
                             MultiBufferSource bufferSource, int packedLight, int packedOverlay) {
        super.renderByItem(stack, displayContext, poseStack, bufferSource, packedLight, packedOverlay);

        if (displayContext.firstPerson()) {
            CoreGeoBone move = getGeoModel().getAnimationProcessor().getBone(MOVE_BONE);
            CoreGeoBone bolt = getGeoModel().getAnimationProcessor().getBone(BOLT_BONE);
            Kar98kGeoModel.capture(itemRenderTranslations, move, bolt,
                    com.apocalypse.zombies.client.GunAimState.getAimProgress());
        }
    }
}
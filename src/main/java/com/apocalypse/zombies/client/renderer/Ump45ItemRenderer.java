package com.apocalypse.zombies.client.renderer;

import com.apocalypse.zombies.client.model.Ump45GeoModel;
import com.apocalypse.zombies.item.Ump45Item;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import software.bernie.geckolib.core.animatable.model.CoreGeoBone;
import software.bernie.geckolib.renderer.GeoItemRenderer;

/**
 * Draws the UMP45 from its GeckoLib model in every display context.
 *
 * <p>The {@code display} block in {@code models/item/ump45.json} is the rifle layout ({@code [-4, 4, 0]}),
 * so the model needs no model-space third-person offset — unlike the Uzi, whose Bedrock-style display
 * rotation required one. After {@code super.renderByItem} the {@code move} chain is handed to
 * {@link Ump45GeoModel#capture} so the first-person arms ride this frame's pose.</p>
 */
public class Ump45ItemRenderer extends GeoItemRenderer<Ump45Item> {

    /**
     * The bone the clips animate; everything else hangs off it, so a hand target transformed by its chain ends
     * up wherever the gun is.
     */
    private static final String MOVE_BONE = "move";

    public Ump45ItemRenderer() {
        super(new Ump45GeoModel());
    }

    @Override
    public void renderByItem(ItemStack stack, ItemDisplayContext displayContext, PoseStack poseStack,
                             MultiBufferSource bufferSource, int packedLight, int packedOverlay) {
        super.renderByItem(stack, displayContext, poseStack, bufferSource, packedLight, packedOverlay);

        if (displayContext.firstPerson()) {
            CoreGeoBone move = getGeoModel().getAnimationProcessor().getBone(MOVE_BONE);
            Ump45GeoModel.capture(itemRenderTranslations, move,
                    com.apocalypse.zombies.client.GunAimState.getAimProgress());
        }
    }
}

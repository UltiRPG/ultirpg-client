package com.ultirpg.client.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.ultirpg.client.dialogue.ProfileHud;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.hud.BossBarHud;
import net.minecraft.text.Text;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(BossBarHud.class)
abstract class BossBarHudMixin {

    @WrapOperation(method = "render", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/DrawContext;"
            + "drawTextWithShadow(Lnet/minecraft/client/font/TextRenderer;Lnet/minecraft/text/Text;III)I"))
    private int ultirpg$hideProfile(DrawContext context, TextRenderer font, Text title, int x, int y, int color,
                                    Operation<Integer> original) {
        if (!ProfileHud.isHidden()) {
            return original.call(context, font, title, x, y, color);
        }
        ProfileHud.drawOthers(context, font, title, x, y, color);
        return x;
    }
}

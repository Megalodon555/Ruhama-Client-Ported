package bleach.a32k.fabric.mixin;

import bleach.a32k.fabric.RuhamaClient;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Minecraft.class)
abstract class AssistedMiningMixin {
    @Inject(method = "continueAttack", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/multiplayer/MultiPlayerGameMode;stopDestroyBlock()V"), cancellable = true)
    private void ruhama$continueAssistedMining(boolean held, CallbackInfo callback) {
        if (!held && RuhamaClient.continueAssistedMining((Minecraft) (Object) this)) callback.cancel();
    }
}

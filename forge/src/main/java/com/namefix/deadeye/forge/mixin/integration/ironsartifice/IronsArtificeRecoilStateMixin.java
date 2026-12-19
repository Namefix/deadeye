package com.namefix.deadeye.forge.mixin.integration.ironsartifice;

import com.namefix.deadeye.client.DeadeyeClient;
import com.namefix.deadeye.server.DeadeyeServer;
import dev.architectury.platform.Platform;
import dev.architectury.utils.Env;
import io.redspace.irons_artifice.data.RecoilState;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = RecoilState.class, remap = false)
public class IronsArtificeRecoilStateMixin {
	@Inject(method = "current", at = @At("HEAD"), cancellable = true)
	private static void deadeye$modifyCurrentRecoilState(LivingEntity living, long now, CallbackInfoReturnable<RecoilState> cir) {
		if(!(living instanceof Player player)) return;
		if(player.level().isClientSide) {
			if(Platform.getEnvironment() == Env.CLIENT && DeadeyeClient.DEADEYE_ENABLED) {
				cir.setReturnValue(RecoilState.NONE);
			}
		} else {
			if(DeadeyeServer.isPlayerInDeadeye(player)
				|| DeadeyeServer.hasPendingIronsArtificeShotMark(player)) {
				cir.setReturnValue(RecoilState.NONE);
			}
		}
	}
}

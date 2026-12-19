package com.namefix.deadeye.mixin.client;

import com.namefix.deadeye.client.DeadeyeClient;
import com.namefix.deadeye.data.PlayerDeadeyeState;
import net.minecraft.client.MouseHandler;
import net.minecraft.util.SmoothDouble;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(MouseHandler.class)
public class MouseHandlerMixin {
	@Shadow private double accumulatedDX;
	@Shadow private double accumulatedDY;
	@Shadow @Final private SmoothDouble smoothTurnX;
	@Shadow @Final private SmoothDouble smoothTurnY;

	@Inject(method = "turnPlayer", at = @At("HEAD"))
	private void deadeye$discardMouseMovement(CallbackInfo ci) {
		if(DeadeyeClient.DEADEYE_ENABLED && DeadeyeClient.DEADEYE_STATE.phase == PlayerDeadeyeState.Phase.SHOOTING) {
			accumulatedDX = 0.0d;
			accumulatedDY = 0.0d;
			smoothTurnX.reset();
			smoothTurnY.reset();
		}
	}

	@Inject(method = "onPress", at = @At("HEAD"), cancellable = true)
	private void deadeye$onMousePress(long window, int button, int action, int mods, CallbackInfo ci) {
		if(DeadeyeClient.handleMouseClickHead(window, button, action, mods)) {
			ci.cancel();
		}
	}
}


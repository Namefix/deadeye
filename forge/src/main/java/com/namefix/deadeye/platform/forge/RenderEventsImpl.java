package com.namefix.deadeye.platform.forge;

import com.namefix.deadeye.client.DeadeyeClient;
import com.namefix.deadeye.platform.RenderEvents;
import com.namefix.deadeye.shader.ShaderManager;
import com.namefix.deadeye.util.ClientUtils;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.eventbus.api.SubscribeEvent;

public class RenderEventsImpl implements RenderEvents {
	@Override
	public void registerRenderLevelLastEvent() {
		MinecraftForge.EVENT_BUS.register(this);
	}

	@SubscribeEvent
	public void onRenderLevelLast(RenderLevelStageEvent event) {
		if(event.getStage() == RenderLevelStageEvent.Stage.AFTER_ENTITIES) {
			ClientUtils.captureWorldProjection(event.getProjectionMatrix(), event.getPoseStack().last().pose());
		}
		if(event.getStage() == RenderLevelStageEvent.Stage.AFTER_LEVEL) {
			DeadeyeClient.render();
			ShaderManager.renderActiveShaders(event.getPartialTick());
		}
	}
}

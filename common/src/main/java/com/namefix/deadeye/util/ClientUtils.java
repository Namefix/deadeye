package com.namefix.deadeye.util;

import com.mojang.blaze3d.platform.Window;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.namefix.deadeye.config.DeadeyeConfig;
import com.namefix.deadeye.config.SyncedConfigCache;
import com.namefix.deadeye.data.DeadeyeTargetData;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector4f;

import static com.namefix.deadeye.client.DeadeyeClient.DEADEYE_STATE;

public class ClientUtils {
	private static final Matrix4f WORLD_TO_CLIP = new Matrix4f();
	private static final Tesselator HUD_TESSELATOR = Tesselator.getInstance();

	public static void onReloadServerConfigButtonClicked() {
		Minecraft mc = Minecraft.getInstance();
		if(mc.level == null) return;
		if(mc.getSingleplayerServer() == null) return;
		SyncedConfigCache.reloadAndSyncIntegratedServer(mc.getSingleplayerServer());
	}

	public static DeadeyeTargetData getNextValidTarget() {
		if(!DEADEYE_STATE.targets.isEmpty()) {
			return DEADEYE_STATE.targets.get(0);
		}
		return null;
	}

	public static Vec2 getHudCoordinates(GuiGraphics ctx, DeadeyeConfig.HUD.HudPosition pos, float size) {
		float inset = size + 4f;
		return switch(pos) {
			case TOP_LEFT -> new Vec2(4, 4);
			case TOP_RIGHT -> new Vec2(ctx.guiWidth() - inset, 4);
			case BOTTOM_LEFT -> new Vec2(4, ctx.guiHeight() - inset);
			case BOTTOM_RIGHT -> new Vec2(ctx.guiWidth() - inset, ctx.guiHeight() - inset);
			case NEAR_HOTBAR -> new Vec2(ctx.guiWidth() / 4f - inset, ctx.guiHeight() - inset);
			case CUSTOM -> new Vec2(DeadeyeConfig.HUD.hudCustomX, DeadeyeConfig.HUD.hudCustomY);
			case DISABLED -> Vec2.ZERO;
		};
	}

	public static void drawHudCircle(GuiGraphics graphics, float centerX, float centerY, float radius, int red, int green, int blue, int alpha) {
		if(radius <= 0f || alpha <= 0) return;
		Matrix4f pose = graphics.pose().last().pose();

		float pixelsPerUnit = pose.m00() * (float) Minecraft.getInstance().getWindow().getGuiScale();
		float halfPixel = 0.5f / pixelsPerUnit;
		float inner = Math.max(0f, radius - halfPixel);
		float outer = radius + halfPixel;
		int segments = Mth.clamp(Mth.ceil(Mth.TWO_PI * Mth.sqrt(outer * pixelsPerUnit)), 48, 256);
		float z = -90f;

		RenderSystem.disableCull();
		RenderSystem.setShader(GameRenderer::getPositionColorShader);
		if(inner > 0f) {
			BufferBuilder fill = HUD_TESSELATOR.getBuilder();
			fill.begin(VertexFormat.Mode.TRIANGLE_FAN, DefaultVertexFormat.POSITION_COLOR);
			fill.vertex(pose, centerX, centerY, z).color(red, green, blue, alpha).endVertex();
			for(int i = 0; i <= segments; i++) {
				float angle = Mth.TWO_PI * i / segments;
				fill.vertex(pose, centerX + Mth.cos(angle) * inner, centerY + Mth.sin(angle) * inner, z).color(red, green, blue, alpha).endVertex();
			}
			BufferUploader.drawWithShader(fill.end());
		}

		BufferBuilder edge = HUD_TESSELATOR.getBuilder();
		edge.begin(VertexFormat.Mode.TRIANGLE_STRIP, DefaultVertexFormat.POSITION_COLOR);
		int innerAlpha = Math.round(alpha * Math.min(1f, radius / halfPixel));
		for(int i = 0; i <= segments; i++) {
			float angle = Mth.TWO_PI * i / segments;
			float x = Mth.cos(angle);
			float y = Mth.sin(angle);
			edge.vertex(pose, centerX + x * inner, centerY + y * inner, z).color(red, green, blue, innerAlpha).endVertex();
			edge.vertex(pose, centerX + x * outer, centerY + y * outer, z).color(red, green, blue, 0).endVertex();
		}
		BufferUploader.drawWithShader(edge.end());
		RenderSystem.enableCull();
	}

	public static HitResult raycastFromPlayer(Player player, double maxDistance) {
		if(player == null) return null;
		Entity cameraEntity = Minecraft.getInstance().getCameraEntity();
		if(cameraEntity == null) cameraEntity = player;

		Vec3 cameraPos = player.getEyePosition(1.0f);
		Vec3 cameraRot = player.getViewVector(1.0f);
		Vec3 raycastContext = cameraPos.add(cameraRot.x * maxDistance, cameraRot.y * maxDistance, cameraRot.z * maxDistance);

		HitResult blockHit = player.level().clip(new ClipContext(cameraPos, raycastContext, ClipContext.Block.VISUAL, ClipContext.Fluid.NONE, player));

		double maxDistanceSqr = maxDistance * maxDistance;
		if(blockHit.getType() != HitResult.Type.MISS) {
			maxDistanceSqr = cameraPos.distanceToSqr(blockHit.getLocation());
		}

		double searchDistance = Math.sqrt(maxDistanceSqr);
		Vec3 entitySearchEnd = cameraPos.add(cameraRot.x * searchDistance, cameraRot.y * searchDistance, cameraRot.z * searchDistance);
		AABB box = cameraEntity.getBoundingBox().expandTowards(cameraRot.scale(searchDistance)).inflate(1.0d, 1.0d, 1.0d);

		EntityHitResult entityHit = ProjectileUtil.getEntityHitResult(cameraEntity, cameraPos, entitySearchEnd, box, (entity -> !entity.isSpectator() && entity.isPickable() && entity instanceof LivingEntity), maxDistanceSqr);

		return entityHit != null ? entityHit : blockHit;
	}

	public static void captureWorldProjection(Matrix4f projection, Matrix4f view) {
		projection.mul(view, WORLD_TO_CLIP);
	}

	public static Vec3 getRenderedMarkPosition(DeadeyeTargetData mark, float partial) {
		if(mark.isInvalid()) return mark.getMarkPosition(1.0f);
		Entity target = mark.target;
		Vec3 position = new Vec3(target.xOld, target.yOld, target.zOld).lerp(target.position(), partial);
		return position.subtract(mark.getMarkOffset());
	}

	public static Vec2 getMarkScreenPosition(DeadeyeTargetData mark, float partial) {
		if(mark.isInvalid()) return null;
		Minecraft mc = Minecraft.getInstance();
		Vec3 relative = getRenderedMarkPosition(mark, partial).subtract(mc.gameRenderer.getMainCamera().getPosition());
		Vector4f clip = WORLD_TO_CLIP.transform(new Vector4f((float) relative.x, (float) relative.y, (float) relative.z, 1f));
		if(clip.w <= 0f) return null;

		Window window = mc.getWindow();
		return new Vec2((1f + clip.x / clip.w) * 0.5f * window.getGuiScaledWidth(),
				(1f - clip.y / clip.w) * 0.5f * window.getGuiScaledHeight());
	}

	public static boolean isOnScreen(Vec2 screenPos) {
		Minecraft minecraft = Minecraft.getInstance();
		Window window = minecraft.getWindow();
		return isOnScreen(screenPos, window.getGuiScaledWidth(), window.getGuiScaledHeight());
	}

	public static boolean isOnScreen(Vec2 screenPos, int screenWidth, int screenHeight) {
		if(screenPos == null) return false;
		if(screenWidth <= 0 || screenHeight <= 0) return false;

		float width = (float) screenWidth;
		float height = (float) screenHeight;

		if(Float.isNaN(screenPos.x) || Float.isNaN(screenPos.y)) return false;
		if(Float.isInfinite(screenPos.x) || Float.isInfinite(screenPos.y)) return false;

		return screenPos.x >= 0f && screenPos.x <= width && screenPos.y >= 0f && screenPos.y <= height;
	}
}
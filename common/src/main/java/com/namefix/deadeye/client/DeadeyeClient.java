package com.namefix.deadeye.client;

import com.namefix.deadeye.config.DeadeyeConfig;
import com.namefix.deadeye.data.DeadeyeTargetData;
import com.namefix.deadeye.data.PlayerDeadeyeState;
import com.namefix.deadeye.data.PlayerSavedData;
import com.namefix.deadeye.interactions.AbstractDeadeyeInteraction;
import com.namefix.deadeye.interactions.PointBlankDeadeyeInteraction;
import com.namefix.deadeye.network.DeadeyeNetwork;
import com.namefix.deadeye.network.payload.*;
import com.namefix.deadeye.platform.PointBlankIntegration;
import com.namefix.deadeye.registry.KeybindRegistry;
import com.namefix.deadeye.server.DeadeyeServer;
import com.namefix.deadeye.shader.ShaderManager;
import com.namefix.deadeye.util.ClientUtils;
import com.namefix.deadeye.util.TickManager;
import com.namefix.deadeye.util.Utils;
import com.mojang.blaze3d.platform.InputConstants;
import dev.architectury.event.EventResult;
import dev.architectury.networking.NetworkManager;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import com.namefix.deadeye.data.PlayerDeadeyeState.Phase;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;
import org.lwjgl.glfw.GLFW;

import java.util.Set;

public class DeadeyeClient {
	public static boolean DEADEYE_ENABLED = false;
	public static PlayerDeadeyeState DEADEYE_STATE = new PlayerDeadeyeState();
	public static PlayerSavedData DEADEYE_DATA = new PlayerSavedData();
	public static float PREVIOUS_TICK_RATE = -1.0f;
	public static float DEADEYE_ENDING = 0.0f;

	private static final String SHADER_NAME = "rdr2_deadeye";
	private static float SHADER_FADE_PROGRESS = 0.0f;
	private static float SHADER_ENDING_VISUAL = 0.0f;
	private static long LAST_SHADER_UPDATE_NS = System.nanoTime();

	// SHOOTING
	private static long LAST_DEADEYE_MARK = 0;
	private static long LAST_DEADEYE_LERP = 0;
	private static long DEADEYE_LERP_START = 0;
	private static Vec2 LAST_TARGET_HEADING = null;
	private static long LAST_DEADEYE_SHOT = 0;
	private static AbstractDeadeyeInteraction CURRENT_PHASE_INTERACTION = null;
	private static long LAST_AUTO_MARK = 0;

	public static final Set<String> PITCH_IGNORED_SOUNDS = Set.of(
			"minecraft:entity.player.levelup",
			"minecraft:ui.button.click",
			"minecraft:ui.toast.in",
			"minecraft:ui.toast.out",
			"minecraft:ui.toast.challenge_complete",
			"pointblank:hit_light",
			"pointblank:hit_heavy",
			"pointblank:hit_headshot"
	);

	public static void initialize() {
		DeadeyeServer.isGamePaused = () -> Minecraft.getInstance().isPaused();
		DeadeyeBowVisuals.registerItemProperties();
	}

	public static float getEffectiveCurrentTickRate() {
		if(!shouldApplyTickRate()) return 20.0f;
		return DeadeyeConfig.Server.deadeyeTickRate <= 0.0f ? 20.0f : DeadeyeConfig.Server.deadeyeTickRate;
	}

	public static float getEffectivePreviousTickRate() {
		if(PREVIOUS_TICK_RATE <= 0.0f) return 20.0f;
		return PREVIOUS_TICK_RATE;
	}

	public static float getClientTickScale() {
		if(!shouldApplyTickRate()) return 1.0f;
		return TickManager.getTickScale(getEffectiveCurrentTickRate(), getEffectivePreviousTickRate());
	}

	public static boolean shouldApplyTickRate() {
		return DEADEYE_ENABLED && PREVIOUS_TICK_RATE > 0.0f;
	}

	public static void render() {
		if(DEADEYE_ENABLED && DEADEYE_STATE.phase == Phase.SHOOTING) {
			consumeAndResetAttackKeys();
		}
		shootingTick();
		autoMark();
		updateShaderVisuals();
		DeadeyeSound.tick();
	}


	public static void shootingTick() {
		Minecraft mc = Minecraft.getInstance();
		if(		mc.isPaused() || !DEADEYE_ENABLED ||
				DEADEYE_STATE.targets.isEmpty() || DEADEYE_STATE.phase != Phase.SHOOTING ||
				mc.player == null || System.currentTimeMillis() - LAST_DEADEYE_LERP < 100
		) return;

		AbstractDeadeyeInteraction interaction = CURRENT_PHASE_INTERACTION;
		if(interaction == null) return;

		if(!interaction.isHoldingWeapon()) {
			requestDeadeye();
			return;
		}

		DeadeyeTargetData target = ClientUtils.getNextValidTarget();
		if(target == null) {
			requestDeadeye();
			return;
		}

		float pPitch = mc.player.getXRot();
		float pYaw = mc.player.getYRot();

		double targetDeltaX = target.target.getX() - target.target.xo;
		double targetDeltaY = target.target.getY() - target.target.yo;
		double targetDeltaZ = target.target.getZ() - target.target.zo;

		double targetVelocityFactor = Mth.clamp(Math.sqrt(targetDeltaX * targetDeltaX + targetDeltaY * targetDeltaY + targetDeltaZ * targetDeltaZ) * 5, 1.0, 7.0);
		long elapsed = System.currentTimeMillis() - DEADEYE_LERP_START;
		if(elapsed > 3_000) targetVelocityFactor *= 4;
		float interpolationFactor = elapsed > 10_000 ? 1.0f :
				(float) (1.0d - Math.exp(-0.5d * TickManager.getRealtimeDeltaTicks(mc) * targetVelocityFactor));

		Vec3 markPosition = ClientUtils.getRenderedMarkPosition(target, TickManager.getGameTimeDeltaPartialTick(mc, false));
		Vec2 targetHeading = Utils.getHeadingFromTarget(mc.player, EntityAnchorArgument.Anchor.EYES, markPosition);
		Vec2 previous = LAST_TARGET_HEADING == null ? targetHeading : LAST_TARGET_HEADING;
		LAST_TARGET_HEADING = targetHeading;

		float finalPitch = pPitch + trackingStep(targetHeading.x - pPitch, targetHeading.x - previous.x, interpolationFactor);
		float finalYaw = pYaw + trackingStep(Mth.wrapDegrees(targetHeading.y - pYaw), Mth.wrapDegrees(targetHeading.y - previous.y), interpolationFactor);

		mc.player.setXRot(finalPitch);
		mc.player.setYRot(finalYaw);

		if(Math.abs(targetHeading.x - finalPitch) < 1f && Math.abs(Mth.wrapDegrees(targetHeading.y - finalYaw)) < 1f) {
			if(System.currentTimeMillis() - LAST_DEADEYE_SHOT < 250) return;

			if(!interaction.hasAmmo()) {
				requestDeadeye();
				return;
			}

			if(!interaction.preShot()) return;

			InformShotPayload shotPayload = new InformShotPayload(target.getMarkPosition(TickManager.getGameTimeDeltaPartialTick(mc, false)).toVector3f());
			var shotBuffer = DeadeyeNetwork.createBuffer();
			shotPayload.write(shotBuffer);
			DeadeyeNetwork.sendToServer(DeadeyeNetwork.INFORM_SHOT, shotBuffer);

			if(interaction.clientSideShoot) interaction.shoot();
			DEADEYE_STATE.targets.remove(target);
			boolean hasMoreTargets = !DEADEYE_STATE.targets.isEmpty();
			interaction.postShot(hasMoreTargets);

			LAST_TARGET_HEADING = null;
			LAST_DEADEYE_LERP = System.currentTimeMillis();
			LAST_DEADEYE_SHOT = System.currentTimeMillis();
			DEADEYE_LERP_START = System.currentTimeMillis();
		}
	}

	private static float trackingStep(float error, float movement, float interpolationFactor) {
		float follow = Mth.clamp(movement, Math.min(0f, error), Math.max(0f, error));
		return Mth.lerp(interpolationFactor, follow, error);
	}

	public static void autoMark() {
		Minecraft mc = Minecraft.getInstance();
		if(mc.isPaused() || !DEADEYE_ENABLED || mc.player == null || System.currentTimeMillis() - LAST_AUTO_MARK < 250 || DEADEYE_STATE.phase == Phase.SHOOTING || DEADEYE_DATA.deadeyeSkill != 1) return;
		LAST_AUTO_MARK = System.currentTimeMillis();
		requestMark();
	}

	public static void initShootingPhase() {
		if(DEADEYE_STATE.targets.isEmpty()) return;
		consumeAndResetAttackKeys();
		CURRENT_PHASE_INTERACTION = Utils.getDeadeyeInteraction(DEADEYE_STATE, Minecraft.getInstance().player, DEADEYE_STATE.markItem);
		LAST_TARGET_HEADING = null;
		LAST_DEADEYE_LERP = System.currentTimeMillis();
		DEADEYE_LERP_START = System.currentTimeMillis();

		DEADEYE_STATE.phase = Phase.SHOOTING;
		if(CURRENT_PHASE_INTERACTION != null) {
			CURRENT_PHASE_INTERACTION.onEnterShootingPhase();
		}
		InformShootingPhasePayload phasePayload = new InformShootingPhasePayload();
		var phaseBuffer = DeadeyeNetwork.createBuffer();
		phasePayload.write(phaseBuffer);
		DeadeyeNetwork.sendToServer(DeadeyeNetwork.INFORM_SHOOTING_PHASE, phaseBuffer);
	}

	public static void onQuit(LocalPlayer localPlayer) {
		if(CURRENT_PHASE_INTERACTION != null) {
			CURRENT_PHASE_INTERACTION.onExitDeadeye();
		} else if(localPlayer != null) {
			AbstractDeadeyeInteraction interaction = Utils.getDeadeyeInteraction(DEADEYE_STATE, localPlayer, localPlayer.getMainHandItem());
			if(interaction != null) {
				interaction.onExitDeadeye();
			}
		}
		DEADEYE_ENABLED = false;
		DEADEYE_STATE = new PlayerDeadeyeState();
		CURRENT_PHASE_INTERACTION = null;
		DeadeyeBowVisuals.reset(); // reset fake bow animation thingy
		hardStopShader();
	}

	public static EventResult onKeyPressed(Minecraft minecraft, int keyCode, int scanCode, int action, int modifiers) {
		if(!canHandleInput(minecraft)) {
			return EventResult.pass();
		}

		boolean isAttackKey = minecraft.options != null && minecraft.options.keyAttack != null &&
				minecraft.options.keyAttack.matches(keyCode, scanCode);

		if(isAttackKey && DEADEYE_ENABLED) {
			if(DEADEYE_STATE.phase == Phase.MARKED && !DEADEYE_STATE.targets.isEmpty()) {
				if(action == GLFW.GLFW_PRESS) {
					initShootingPhase();
					consumeAndResetAttackKeys();
					return EventResult.interruptFalse();
				}
			} else if(DEADEYE_STATE.phase == Phase.SHOOTING) {
				consumeAndResetAttackKeys();
				return EventResult.interruptFalse();
			}
		}

		return handleKeybindActivation(
			KeybindRegistry.DEADEYE_TOGGLE.matches(keyCode, scanCode),
			KeybindRegistry.DEADEYE_MARK.matches(keyCode, scanCode),
			KeybindRegistry.DEADEYE_SHOOT_TARGETS.matches(keyCode, scanCode),
			KeybindRegistry.DEADEYE_INFO_SHOW.matches(keyCode, scanCode),
			action
		);
	}

	public static EventResult onMouseClicked(Minecraft minecraft, int button, int action, int modifiers) {
		if(!canHandleInput(minecraft)) {
			return EventResult.pass();
		}

		boolean isAttackClick = (button == GLFW.GLFW_MOUSE_BUTTON_LEFT) ||
				(minecraft.options != null && minecraft.options.keyAttack != null && minecraft.options.keyAttack.matchesMouse(button));

		if(isAttackClick && DEADEYE_ENABLED) {
			if(DEADEYE_STATE.phase == Phase.MARKED && !DEADEYE_STATE.targets.isEmpty()) {
				if(action == GLFW.GLFW_PRESS) {
					initShootingPhase();
					consumeAndResetAttackKeys();
					return EventResult.interruptFalse();
				}
			} else if(DEADEYE_STATE.phase == Phase.SHOOTING) {
				consumeAndResetAttackKeys();
				return EventResult.interruptFalse();
			}
		}

		return handleKeybindActivation(
			KeybindRegistry.DEADEYE_TOGGLE.matchesMouse(button),
			KeybindRegistry.DEADEYE_MARK.matchesMouse(button),
			KeybindRegistry.DEADEYE_SHOOT_TARGETS.matchesMouse(button),
			KeybindRegistry.DEADEYE_INFO_SHOW.matchesMouse(button),
			action
		);
	}

	public static boolean handleMouseClickHead(long window, int button, int action, int mods) {
		Minecraft mc = Minecraft.getInstance();
		if(mc == null || mc.getWindow() == null || window != mc.getWindow().getWindow()) {
			return false;
		}

		if(!canHandleInput(mc)) {
			return false;
		}

		boolean isAttackClick = (button == GLFW.GLFW_MOUSE_BUTTON_LEFT) ||
				(mc.options != null && mc.options.keyAttack != null && mc.options.keyAttack.matchesMouse(button));

		if(!isAttackClick) {
			return false;
		}

		if(DEADEYE_ENABLED) {
			if(DEADEYE_STATE.phase == Phase.MARKED && !DEADEYE_STATE.targets.isEmpty()) {
				if(action == GLFW.GLFW_PRESS) {
					initShootingPhase();
					consumeAndResetAttackKeys();
					return true;
				}
			} else if(DEADEYE_STATE.phase == Phase.SHOOTING) {
				consumeAndResetAttackKeys();
				return true;
			}
		}

		return false;
	}

	public static void consumeAndResetAttackKeys() {
		Minecraft mc = Minecraft.getInstance();
		if(mc != null && mc.options != null) {
			if(mc.options.keyAttack != null) {
				mc.options.keyAttack.setDown(false);
				while(mc.options.keyAttack.consumeClick()) {}
			}
			if(mc.options.keyMappings != null) {
				for(KeyMapping mapping : mc.options.keyMappings) {
					if(mapping != null && mapping.matchesMouse(GLFW.GLFW_MOUSE_BUTTON_LEFT)) {
						mapping.setDown(false);
						while(mapping.consumeClick()) {}
					}
				}
			}
		}
		KeyMapping.set(InputConstants.Type.MOUSE.getOrCreate(GLFW.GLFW_MOUSE_BUTTON_LEFT), false);
	}

	public static boolean canHandleInput(Minecraft minecraft) {
		return minecraft != null &&
			minecraft.level != null &&
			minecraft.player != null &&
			!minecraft.player.isSpectator() &&
			minecraft.player.isAlive() &&
			minecraft.screen == null;
	}

	private static EventResult handleKeybindActivation(boolean toggleMatch, boolean markMatch, boolean shootMatch, boolean info, int action) {
		if(action != GLFW.GLFW_PRESS) {
			return EventResult.pass();
		}

		if(toggleMatch) {
			requestDeadeye();
			return EventResult.interruptFalse();
		}

		if(markMatch && DEADEYE_ENABLED && DEADEYE_STATE.phase != Phase.SHOOTING && DEADEYE_DATA.deadeyeSkill != 1) {
			requestMark();
			return EventResult.interruptFalse();
		}

		if(shootMatch && DEADEYE_ENABLED && DEADEYE_STATE.phase == Phase.MARKED) {
			initShootingPhase();
			return EventResult.interruptFalse();
		}

		if(DeadeyeConfig.HUD.enableInfoToast && info && !DeadeyeHud.isDeadeyeInfoVisible()) {
			DeadeyeHud.showDeadeyeInfo();
			DeadeyeSound.playUIAppear();
			return EventResult.interruptFalse();
		}

		return EventResult.pass();
	}

	private static void setDeadeyeState(boolean enabled) {
		if(DEADEYE_ENABLED == enabled) return;
		DEADEYE_ENABLED = enabled;

		Player player = Minecraft.getInstance().player;

		if(enabled) {
			SHADER_FADE_PROGRESS = 0.0f;
			if(DeadeyeConfig.Client.enableLightLeak) DeadeyeHud.playLightLeak();
			DeadeyeSound.playEnterSound();
			DeadeyeSound.startBackgroundSounds();
			calculateDeadeyeEnding();

			AbstractDeadeyeInteraction interaction = Utils.getDeadeyeInteraction(DEADEYE_STATE, player, player.getMainHandItem());
			if(interaction != null) {
				interaction.onEnterDeadeye();
			}
		} else {
			if(CURRENT_PHASE_INTERACTION != null) {
				CURRENT_PHASE_INTERACTION.onExitDeadeye();
			} else if(player != null) {
				AbstractDeadeyeInteraction interaction = Utils.getDeadeyeInteraction(DEADEYE_STATE, player, player.getMainHandItem());
				if(interaction != null) {
					interaction.onExitDeadeye();
				}
			}
			DEADEYE_STATE.phase = Phase.IDLE;
			DEADEYE_STATE.targets.clear();
			DEADEYE_STATE.markItem = null;
			CURRENT_PHASE_INTERACTION = null;
			DeadeyeBowVisuals.reset(); // reset fake bow thingy
			DeadeyeSound.playExitSound();
			DeadeyeSound.stopBackgroundSounds();

			DEADEYE_ENDING = 0.0f;
		}
	}

	private static void calculateDeadeyeEnding() {
		DEADEYE_ENDING = Mth.clamp(1f - ((DEADEYE_DATA.deadeyeCore/20f)+(DEADEYE_DATA.deadeyeMeter/20f)), 0.0f, 1.0f);
	}

	// Request Dead Eye toggle from the server
	public static void requestDeadeye() {
		if(DEADEYE_DATA.deadeyeSkill <= 0 || DEADEYE_DATA.deadeyeMeter + DEADEYE_DATA.deadeyeCore <= 0f) return;
		RequestDeadeyePayload togglePayload = new RequestDeadeyePayload();
		var toggleBuffer = DeadeyeNetwork.createBuffer();
		togglePayload.write(toggleBuffer);
		DeadeyeNetwork.sendToServer(DeadeyeNetwork.REQUEST_DEADEYE, toggleBuffer);
	}

	public static void requestMark() {
		Minecraft mc = Minecraft.getInstance();
		if(DEADEYE_STATE.phase == Phase.SHOOTING) return;
		Player player = mc.player;
		if(player == null) return;
		if(System.currentTimeMillis() - LAST_DEADEYE_MARK < 250) return;

		AbstractDeadeyeInteraction interaction = Utils.getDeadeyeInteraction(DEADEYE_STATE, player, player.getMainHandItem());
		if(interaction == null) return;
		if(DEADEYE_STATE.targets.size() > 50) return;
		if(!interaction.preMark()) return;

		HitResult hit = ClientUtils.raycastFromPlayer(player, 4000.0);
		if(hit == null || hit.getType() != HitResult.Type.ENTITY) return;
		EntityHitResult entityHit = (EntityHitResult) hit;

		LivingEntity target = (LivingEntity) entityHit.getEntity();
		RequestMarkPayload markPayload = new RequestMarkPayload(hit.getLocation().toVector3f(), target.getId());
		var markBuffer = DeadeyeNetwork.createBuffer();
		markPayload.write(markBuffer);
		DeadeyeNetwork.sendToServer(DeadeyeNetwork.REQUEST_MARK_C2S, markBuffer);
	}

	// Handle server Dead Eye phase
	public static void handleDeadeyeState(DeadeyeStatePayload payload, NetworkManager.PacketContext packetContext) {
		setDeadeyeState(payload.state());
		PREVIOUS_TICK_RATE = payload.previousTickrate();
		DEADEYE_STATE.phase = Phase.values()[payload.phase()];

		if(DEADEYE_STATE.phase == Phase.SHOOTING) initShootingPhase();
	}

	public static void handleDeadeyeMark(RequestMarkPayload payload, NetworkManager.PacketContext packetContext) {
		Minecraft mc = Minecraft.getInstance();
		AbstractDeadeyeInteraction interaction = Utils.getDeadeyeInteraction(DEADEYE_STATE, mc.player, mc.player.getMainHandItem());
		if(interaction == null) return;
		Entity target = mc.level.getEntity(payload.entityId());
		if(target == null) return;
		LAST_DEADEYE_MARK = System.currentTimeMillis();
		DEADEYE_STATE.targets.add(new DeadeyeTargetData(target, new Vec3(payload.markPos())));
		DEADEYE_STATE.markItem = interaction.getItemStack();
		DeadeyeSound.playMarkSound();

		interaction.postMark();
	}

	public static void handleLevelData(LevelDataPayload payload, NetworkManager.PacketContext packetContext) {
		DEADEYE_DATA.deadeyeSkill = payload.deadeyeSkill();
		DEADEYE_DATA.deadeyeLevel = payload.deadeyeLevel();
		DEADEYE_DATA.deadeyeXp = payload.deadeyeXp();
	}

	public static void handleMeterData(MeterDataPayload payload, NetworkManager.PacketContext packetContext) {
		DeadeyeHud.beginMeterUpdate(payload.deadeyeMeter(), payload.deadeyeCore());
		DEADEYE_DATA.deadeyeMeter = payload.deadeyeMeter();
		DEADEYE_DATA.deadeyeCore = payload.deadeyeCore();
		calculateDeadeyeEnding();
	}

	public static void handleThresholdToast(DeadeyeThresholdPayload payload, NetworkManager.PacketContext packetContext) {
		if(DeadeyeConfig.HUD.enableInfoToast) {
			DeadeyeHud.showDeadeyeLevelUp(payload.threshold());
			DeadeyeSound.playUIAppear();
		}
		if(payload.threshold() == 100) {
			DeadeyeSound.playUILevelUp();
		}
	}

	private static void updateShaderVisuals() {
		boolean shadersAllowed = DeadeyeConfig.Client.enableShaders;
		float desiredFade = (shadersAllowed && DEADEYE_ENABLED) ? 1.0f : 0.0f;
		float deltaSeconds = computeShaderDelta();
		float fadeSpeed = desiredFade > SHADER_FADE_PROGRESS ? 9.75f : 6.6f;
		SHADER_FADE_PROGRESS = approach(SHADER_FADE_PROGRESS, desiredFade, deltaSeconds * fadeSpeed);
		SHADER_ENDING_VISUAL = approach(SHADER_ENDING_VISUAL, DEADEYE_ENDING, deltaSeconds * 1.5f);

		boolean shouldKeepAlive = shadersAllowed && (desiredFade > 0.0f || SHADER_FADE_PROGRESS > 0.002f);
		if(shouldKeepAlive) {
			if(!ShaderManager.isShaderActive(SHADER_NAME)) {
				ShaderManager.activateShader(SHADER_NAME);
			}
			ShaderManager.setUniform(SHADER_NAME, "Fade", SHADER_FADE_PROGRESS);
			ShaderManager.setUniform(SHADER_NAME, "Ending", SHADER_ENDING_VISUAL);
		} else if(ShaderManager.isShaderActive(SHADER_NAME)) {
			ShaderManager.deactivateShader(SHADER_NAME);
		}
	}

	private static float computeShaderDelta() {
		long now = System.nanoTime();
		float seconds = (now - LAST_SHADER_UPDATE_NS) / 1_000_000_000f;
		LAST_SHADER_UPDATE_NS = now;
		return Mth.clamp(seconds, 0.0f, 0.1f);
	}

	private static float approach(float current, float target, float delta) {
		if(current < target) {
			return Math.min(target, current + delta);
		}
		return Math.max(target, current - delta);
	}

	private static void hardStopShader() {
		SHADER_FADE_PROGRESS = 0.0f;
		SHADER_ENDING_VISUAL = 0.0f;
		LAST_SHADER_UPDATE_NS = System.nanoTime();
		if(ShaderManager.isShaderActive(SHADER_NAME)) {
			ShaderManager.deactivateShader(SHADER_NAME);
		}
	}

}

package com.namefix.deadeye.forge.mixin.integration;

import com.namefix.deadeye.mixin.integration.IntegrationMixinPluginBase;
import net.minecraftforge.fml.ModList;

public final class ForgeIntegrationMixinPlugin extends IntegrationMixinPluginBase {
	@Override
	protected boolean isModLoaded(String modId) {
		try {
			Class<?> fmlLoaderClass = Class.forName("net.minecraftforge.fml.loading.FMLLoader");
			Object loadingModList = fmlLoaderClass.getMethod("getLoadingModList").invoke(null);
			if (loadingModList != null) {
				Object modFile = loadingModList.getClass().getMethod("getModFileById", String.class).invoke(loadingModList, modId);
				return modFile != null;
			}
		} catch (Throwable ignored) {
		}

		ModList modList = ModList.get();
		if (modList != null) {
			return modList.isLoaded(modId);
		}

		return true;
	}

	@Override
	protected void registerMixins() {
		//pointblank
		registerIntegrationMixin("com.namefix.deadeye.forge.mixin.integration.pointblank.PointBlankGunMixin", "pointblank");
		registerIntegrationMixin("com.namefix.deadeye.forge.mixin.integration.pointblank.PointBlankFireModeFeatureMixin", "pointblank");
		registerIntegrationMixin("com.namefix.deadeye.forge.mixin.integration.pointblank.PointBlankGunClientMixin", "pointblank");
		registerIntegrationMixin("com.namefix.deadeye.forge.mixin.integration.pointblank.PointBlankGunClientStateAccessor", "pointblank");

		//tacz
		registerIntegrationMixin("com.namefix.deadeye.forge.mixin.integration.tacz.TACZInaccuracyTypeMixin", "tacz");
		registerIntegrationMixin("com.namefix.deadeye.forge.mixin.integration.tacz.TACZLivingEntityDrawGunMixin", "tacz");
		registerIntegrationMixin("com.namefix.deadeye.forge.mixin.integration.tacz.TACZModernKineticGunItemMixin", "tacz");

		//jeg
		registerIntegrationMixin("com.namefix.deadeye.forge.mixin.integration.jeg.JEGShootingHandlerCooldownMixin", "jeg");
		registerIntegrationMixin("com.namefix.deadeye.forge.mixin.integration.jeg.JEGAnimatedGunItemMixin", "jeg");
		registerIntegrationMixin("com.namefix.deadeye.forge.mixin.integration.jeg.JEGGunEnchantmentHelperMixin", "jeg");
		registerIntegrationMixin("com.namefix.deadeye.forge.mixin.integration.jeg.JEGProjectileEntityMixin", "jeg");

		//sg
		registerIntegrationMixin("com.namefix.deadeye.forge.mixin.integration.sg.SGShootingHandlerCooldownMixin", "scguns");
		registerIntegrationMixin("com.namefix.deadeye.forge.mixin.integration.sg.SGAnimatedGunItemMixin", "scguns");
		registerIntegrationMixin("com.namefix.deadeye.forge.mixin.integration.sg.SGGunModifierHelperMixin", "scguns");
		registerIntegrationMixin("com.namefix.deadeye.forge.mixin.integration.sg.SGProjectileEntityMixin", "scguns");

		//ironsartifice
		registerIntegrationMixin("com.namefix.deadeye.forge.mixin.integration.ironsartifice.IronsArtificeFireDelayStateMixin", "irons_artifice");
		registerIntegrationMixin("com.namefix.deadeye.forge.mixin.integration.ironsartifice.IronsArtificeGunplayManagerMixin", "irons_artifice");
		registerIntegrationMixin("com.namefix.deadeye.forge.mixin.integration.ironsartifice.IronsArtificeRecoilManagerMixin", "irons_artifice");
		registerIntegrationMixin("com.namefix.deadeye.forge.mixin.integration.ironsartifice.IronsArtificeRecoilStateMixin", "irons_artifice");
	}
}

package com.ariesninja.charterwright.registry;

import com.ariesninja.charterwright.Charterwright;
import com.ariesninja.charterwright.entity.BuilderNpcEntity;
import com.ariesninja.charterwright.entity.GuardNpcEntity;
import com.ariesninja.charterwright.entity.SettlementCitizenEntity;
import com.ariesninja.charterwright.entity.SettlementLeaderEntity;
import com.ariesninja.charterwright.entity.SettlerNpcEntity;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.entity.EntityAttributeCreationEvent;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * EntityType and attribute registrations for Charterwright.
 */
public final class CWEntities {

    public static final DeferredRegister<EntityType<?>> ENTITY_TYPES =
            DeferredRegister.create(Registries.ENTITY_TYPE, Charterwright.MODID);

    public static final DeferredHolder<EntityType<?>, EntityType<BuilderNpcEntity>> BUILDER_NPC =
            ENTITY_TYPES.register("builder_npc", () -> EntityType.Builder.of(BuilderNpcEntity::new, MobCategory.MISC)
                    .sized(0.6F, 1.95F)
                    .clientTrackingRange(8)
                    .build("builder_npc"));

    public static final DeferredHolder<EntityType<?>, EntityType<SettlerNpcEntity>> SETTLER_NPC =
            ENTITY_TYPES.register("settler_npc", () -> EntityType.Builder.of(SettlerNpcEntity::new, MobCategory.MISC)
                    .sized(0.6F, 1.95F)
                    .clientTrackingRange(8)
                    .build("settler_npc"));

    public static final DeferredHolder<EntityType<?>, EntityType<GuardNpcEntity>> GUARD_NPC =
            ENTITY_TYPES.register("guard_npc", () -> EntityType.Builder.of(GuardNpcEntity::new, MobCategory.MISC)
                    .sized(0.6F, 1.95F)
                    .clientTrackingRange(8)
                    .build("guard_npc"));

    public static final DeferredHolder<EntityType<?>, EntityType<SettlementLeaderEntity>> SETTLEMENT_LEADER =
            ENTITY_TYPES.register("settlement_leader", () -> EntityType.Builder.of(SettlementLeaderEntity::new, MobCategory.MISC)
                    .sized(0.6F, 1.95F)
                    .clientTrackingRange(8)
                    .build("settlement_leader"));

    public static final DeferredHolder<EntityType<?>, EntityType<SettlementCitizenEntity>> SETTLEMENT_CITIZEN =
            ENTITY_TYPES.register("settlement_citizen", () -> EntityType.Builder.of(SettlementCitizenEntity::new, MobCategory.MISC)
                    .sized(0.6F, 1.95F)
                    .clientTrackingRange(8)
                    .build("settlement_citizen"));

    private CWEntities() {
    }

    public static void register(IEventBus modEventBus) {
        ENTITY_TYPES.register(modEventBus);
        modEventBus.addListener(CWEntities::onEntityAttributeCreation);
    }

    private static void onEntityAttributeCreation(EntityAttributeCreationEvent event) {
        event.put(BUILDER_NPC.get(), BuilderNpcEntity.createAttributes().build());
        event.put(SETTLER_NPC.get(), SettlerNpcEntity.createAttributes().build());
        event.put(GUARD_NPC.get(), GuardNpcEntity.createAttributes().build());
        event.put(SETTLEMENT_LEADER.get(), SettlementLeaderEntity.createAttributes().build());
        event.put(SETTLEMENT_CITIZEN.get(), SettlementCitizenEntity.createAttributes().build());
    }
}

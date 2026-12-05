package net.hectare100.benthosbathos.client.renderer;

import net.hectare100.benthosbathos.BenthosBathos;
import net.hectare100.benthosbathos.registry.ModEffects;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.world.scores.Scoreboard;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

@EventBusSubscriber(modid = BenthosBathos.MODID, value = Dist.CLIENT)
public class BloodTideRadarRenderer {

    private static final double DETECT_RADIUS = 24.0D;
    private static final String BLOOD_TIDE_TEAM_NAME = "bb_blood_tide_red";

    private static final List<LivingEntity> DETECTED_TARGETS = new ArrayList<>();
    private static final Set<Integer> FORCED_GLOW_IDS = new HashSet<>();
    private static final Set<String> TEAM_ADDED_ENTRIES = new HashSet<>();

    // クライアント側の発光フラグ（sharedFlag 6）を直接操作するためのキャッシュ
    private static Method setSharedFlagMethod;
    private static boolean reflectionFailed = false;

    private static void setClientGlowingFlag(Entity entity, boolean glowing) {
        if (reflectionFailed) return;
        try {
            if (setSharedFlagMethod == null) {
                setSharedFlagMethod = Entity.class.getDeclaredMethod("setSharedFlag", int.class, boolean.class);
                setSharedFlagMethod.setAccessible(true);
            }
            setSharedFlagMethod.invoke(entity, 6, glowing);
        } catch (Exception e) {
            reflectionFailed = true;
            BenthosBathos.LOGGER.error("Failed to access Entity.setSharedFlag for Blood Tide outline", e);
        }
    }

    /**
     * 1. 検知フェーズ：毎ティック周囲24m以内の敵対モブを収集
     */
    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        Player player = mc.player;

        DETECTED_TARGETS.clear();
        if (level == null || player == null || !player.hasEffect(ModEffects.SWELLING_BLOOD_TIDE)) {
            return;
        }

        List<LivingEntity> nearby = level.getEntitiesOfClass(
                LivingEntity.class,
                player.getBoundingBox().inflate(DETECT_RADIUS),
                e -> isDetectableHostile(e, player)
        );
        DETECTED_TARGETS.addAll(nearby);
    }

    private static boolean isDetectableHostile(LivingEntity entity, Player player) {
        if (!entity.isAlive() || entity == player || entity.isAlliedTo(player)) {
            return false;
        }
        if (entity instanceof Enemy || entity.getType().getCategory() == MobCategory.MONSTER) {
            return true;
        }
        return entity instanceof Mob mob && mob.getTarget() == player;
    }

    /**
     * 2. 描画フェーズ：
     * エンティティ描画直前（AFTER_SKY）に赤チーム＋共有発光フラグ6を立て、
     * バニラの壁貫通アウトラインシェーダーで赤色シルエットを描画させた直後（AFTER_ENTITIES）に元へ戻す
     */
    @SubscribeEvent
    public static void onRenderLevelStage(RenderLevelStageEvent event) {
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        Player player = mc.player;

        if (level == null || player == null) {
            FORCED_GLOW_IDS.clear();
            TEAM_ADDED_ENTRIES.clear();
            return;
        }

        Scoreboard scoreboard = level.getScoreboard();
        PlayerTeam redTeam = scoreboard.getPlayerTeam(BLOOD_TIDE_TEAM_NAME);
        if (redTeam == null) {
            redTeam = scoreboard.addPlayerTeam(BLOOD_TIDE_TEAM_NAME);
            redTeam.setColor(ChatFormatting.RED);
        }

        if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_SKY) {
            FORCED_GLOW_IDS.clear();
            TEAM_ADDED_ENTRIES.clear();

            if (!player.hasEffect(ModEffects.SWELLING_BLOOD_TIDE) || DETECTED_TARGETS.isEmpty()) {
                return;
            }

            for (LivingEntity target : DETECTED_TARGETS) {
                if (!target.isAlive()) continue;

                // もともと発光していないモブだけフラグを立て、描画後に正しく戻せるように記録
                if (!target.isCurrentlyGlowing()) {
                    setClientGlowingFlag(target, true);
                    FORCED_GLOW_IDS.add(target.getId());
                }

                String entry = target.getScoreboardName();
                if (scoreboard.getPlayersTeam(entry) == null) {
                    scoreboard.addPlayerToTeam(entry, redTeam);
                    TEAM_ADDED_ENTRIES.add(entry);
                }
            }
        } else if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_ENTITIES) {
            if (FORCED_GLOW_IDS.isEmpty() && TEAM_ADDED_ENTRIES.isEmpty()) {
                return;
            }

            for (int id : FORCED_GLOW_IDS) {
                Entity entity = level.getEntity(id);
                if (entity != null) {
                    setClientGlowingFlag(entity, false);
                }
            }

            for (String entry : TEAM_ADDED_ENTRIES) {
                if (scoreboard.getPlayersTeam(entry) == redTeam) {
                    scoreboard.removePlayerFromTeam(entry, redTeam);
                }
            }

            FORCED_GLOW_IDS.clear();
            TEAM_ADDED_ENTRIES.clear();
        }
    }
}
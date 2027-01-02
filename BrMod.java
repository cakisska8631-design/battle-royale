package kr.br;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Identifier;

import static net.minecraft.server.command.CommandManager.argument;
import static net.minecraft.server.command.CommandManager.literal;

public class BrMod implements ModInitializer {
    public static final String ID = "botroyale";
    public static Identifier id(String path) { return Identifier.of(ID, path); }

    @Override
    public void onInitialize() {
        ModContent.register();
        CommandRegistrationCallback.EVENT.register((d, access, env) -> d.register(literal("br")
            .then(literal("start")
                .then(argument("count", IntegerArgumentType.integer(2, 200))
                    .then(argument("level", IntegerArgumentType.integer(0, 2)).then(argument("size", IntegerArgumentType.integer(0, 2)).executes(c -> {
                        Game.start(c.getSource().getPlayerOrThrow(),
                            IntegerArgumentType.getInteger(c, "count"), IntegerArgumentType.getInteger(c, "level"), IntegerArgumentType.getInteger(c, "size"));
                        return 1;
                    })))))
            .then(literal("stop").executes(c -> { Game.stop("게임을 중단했어요"); return 1; }))
            .then(literal("skill").executes(c -> { Game.playerSkill(c.getSource().getPlayerOrThrow()); return 1; }))
            .then(literal("kit").then(argument("n", IntegerArgumentType.integer(1, 20)).executes(c -> {
                Game.testKit(c.getSource().getPlayerOrThrow(), Kit.values()[IntegerArgumentType.getInteger(c, "n") - 1]);
                return 1;
            })))));
        ServerTickEvents.END_SERVER_TICK.register(Game::tick);
        ServerLivingEntityEvents.ALLOW_DEATH.register((entity, source, amount) -> {
            if (entity instanceof ServerPlayerEntity p && Game.isPlayer(p)) {
                p.setHealth(p.getMaxHealth());
                Game.stop("탈락! " + Game.aliveCount() + "등");
                return false;
            }
            return true;
        });
        ServerLivingEntityEvents.AFTER_DEATH.register(Game::onDeath);
        UseBlockCallback.EVENT.register((player, world, hand, hit) -> {
            if (!world.isClient && player instanceof ServerPlayerEntity p) Game.onOpen(p, hit.getBlockPos());
            return ActionResult.PASS;
        });
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> Game.restore(handler.player));
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> Game.stop("게임이 저장 전에 종료됐어요"));
    }
}

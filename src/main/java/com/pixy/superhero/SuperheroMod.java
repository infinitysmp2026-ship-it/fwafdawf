package com.pixy.superhero;

import com.pixy.superhero.sonic.SonicFxPayload;
import com.pixy.superhero.sonic.SonicPunchAbility;
import com.pixy.superhero.sonic.SonicWaveAbility;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.command.argument.EntityArgumentType;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.server.command.CommandManager;
import net.minecraft.server.command.ServerCommandSource;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class SuperheroMod implements ModInitializer {
    public static final String MOD_ID = "superhero_abilities";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    @Override
    public void onInitialize() {
        SonicConfig.load();

        PayloadTypeRegistry.playS2C().register(SonicFxPayload.ID, SonicFxPayload.CODEC);

        // Add future abilities here: AbilityRegistry.register(new MyNextAbility());
        AbilityRegistry.register(new SonicPunchAbility());

        SonicWaveConfig.load();
        SonicWaveAbility sonicWave = new SonicWaveAbility();
        AbilityRegistry.register(sonicWave);

        ServerTickEvents.END_SERVER_TICK.register(server -> {
            for (Ability a : AbilityRegistry.all()) a.tick(server);
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            for (Ability a : AbilityRegistry.all()) a.shutdown();
        });

        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) -> {
            // NOTE: 1.21.9+ permission API. For <= 1.21.8 use: .requires(src -> src.hasPermissionLevel(2))
            LiteralArgumentBuilder<ServerCommandSource> root = CommandManager.literal("superhero")
                    .requires(CommandManager.requirePermissionLevel(CommandManager.GAMEMASTERS_CHECK));

            for (Ability ability : AbilityRegistry.all()) {
                root.then(CommandManager.literal(ability.id())
                        .then(CommandManager.argument("attacker", EntityArgumentType.entity())
                                .executes(ctx -> run(ctx, ability, null))
                                .then(CommandManager.argument("target", EntityArgumentType.player())
                                        .executes(ctx -> run(ctx, ability,
                                                EntityArgumentType.getPlayer(ctx, "target"))))));
            }

            root.then(CommandManager.literal("reload").executes(ctx -> {
                SonicConfig.load();
                SonicWaveConfig.load();
                ctx.getSource().sendFeedback(() -> Text.literal("Superhero config reloaded."), true);
                return 1;
            }));

            dispatcher.register(root);

            // /sonicwave <attacker> <victim>   (names, UUIDs or selectors like @e[name=Foresty,limit=1])
            dispatcher.register(CommandManager.literal("sonicwave")
                    .requires(CommandManager.requirePermissionLevel(CommandManager.GAMEMASTERS_CHECK))
                    .then(CommandManager.argument("attacker", EntityArgumentType.entity())
                            .then(CommandManager.argument("victim", EntityArgumentType.entity())
                                    .executes(ctx -> {
                                        Entity attacker = EntityArgumentType.getEntity(ctx, "attacker");
                                        Entity victim = EntityArgumentType.getEntity(ctx, "victim");
                                        String error = sonicWave.start(ctx.getSource().getServer(), attacker, victim);
                                        if (error != null) {
                                            ctx.getSource().sendError(Text.literal(error));
                                            return 0;
                                        }
                                        ctx.getSource().sendFeedback(() -> Text.literal("Attack Started"), true);
                                        return 1;
                                    }))));
        });
    }

    private static int run(CommandContext<ServerCommandSource> ctx, Ability ability, ServerPlayerEntity target)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        Entity e = EntityArgumentType.getEntity(ctx, "attacker");
        ServerWorld world = ctx.getSource().getWorld();
        if (!(e instanceof LivingEntity living) || world.getEntity(e.getUuid()) != e) {
            ctx.getSource().sendError(Text.literal("Attacker must be a living entity in your current dimension."));
            return 0;
        }
        if (!ability.tryStart(world, living, target)) {
            ctx.getSource().sendError(Text.literal(
                    "Could not start: no eligible target in range, ability on cooldown, or already running."));
            return 0;
        }
        ctx.getSource().sendFeedback(() -> Text.literal("Started " + ability.id() + "."), true);
        return 1;
    }
}

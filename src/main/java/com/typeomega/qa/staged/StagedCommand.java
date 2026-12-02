package com.typeomega.qa.staged;

import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraftforge.event.RegisterCommandsEvent;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.typeomega.qa.OmegaQA;

import java.nio.file.Path;

/** {@code /omegaqa staged run <plan.jsonl> <out.jsonl>}: the staged playthrough (see the pack's staged_plan.py). */
public final class StagedCommand {

    private StagedCommand() {}

    public static void register(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal(OmegaQA.MOD_ID).requires(s -> s.hasPermission(2))
                .then(Commands.literal("staged").then(Commands.literal("run")
                        .then(Commands.argument("plan", StringArgumentType.string())
                                .then(Commands.argument("out", StringArgumentType.string()).executes(ctx -> {
                                    try {
                                        String msg = StagedRunner.start(ctx.getSource().getLevel(),
                                                Path.of(StringArgumentType.getString(ctx, "plan")),
                                                Path.of(StringArgumentType.getString(ctx, "out")));
                                        ctx.getSource().sendSuccess(() -> Component.literal(msg), false);
                                        OmegaQA.LOGGER.info("[omegaqa staged] {}", msg);
                                        return 1;
                                    } catch (java.io.IOException e) {
                                        ctx.getSource().sendFailure(Component.literal("cannot read plan: " + e));
                                        return 0;
                                    }
                                }))))));
    }

    public static void init(net.minecraftforge.eventbus.api.IEventBus bus) {
        bus.addListener(StagedCommand::register);
        bus.addListener(StagedRunner::onServerTick);
    }
}

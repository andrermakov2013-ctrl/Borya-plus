package dev.boryaplus.command;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.arguments.LongArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import dev.boryaplus.data.BoryaWorldData;
import dev.boryaplus.compat.IntegrationManager;
import dev.boryaplus.compat.IntegrationSkillCatalog;
import dev.boryaplus.compat.CreateRecipeCatalog;
import dev.boryaplus.compat.CreateCrafterRecipeMatcher;
import dev.boryaplus.resource.ResourceMonitor;
import net.donila.friend.entity.BoryaEntity;
import net.donila.friend.wheel.Wheel;
import net.donila.friend.wheel.WheelPick;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * Server-side Borya Plus commands.
 *
 * World ownership is stored by UUID. Personal communication preferences are
 * stored separately for each player in the same world's SavedData.
 */
public final class BoryaCommands {
    private BoryaCommands() {
    }

    public static void onRegisterCommands(RegisterCommandsEvent event) {
        CommandDispatcher<CommandSourceStack> dispatcher = event.getDispatcher();
        dispatcher.register(Commands.literal("borya")
                .then(Commands.literal("owner")
                        .executes(context -> showOwner(context.getSource())))
                .then(Commands.literal("skills")
                        .requires(BoryaCommands::isPlayer)
                        .executes(context -> showSkills(context.getSource())))
                .then(Commands.literal("skill")
                        .requires(BoryaCommands::isPlayer)
                        .then(Commands.argument("skill", StringArgumentType.word())
                                .suggests((context, builder) -> SharedSuggestionProvider.suggest(BoryaWorldData.skillIds(), builder))
                                .executes(context -> showSkill(context.getSource(), StringArgumentType.getString(context, "skill")))
                                .then(Commands.literal("add")
                                        .then(Commands.argument("levels", IntegerArgumentType.integer(1, 100))
                                                .executes(context -> changeSkill(context.getSource(), StringArgumentType.getString(context, "skill"), IntegerArgumentType.getInteger(context, "levels")))))
                                .then(Commands.literal("set")
                                        .then(Commands.argument("level", IntegerArgumentType.integer(1, 100))
                                                .executes(context -> setSkill(context.getSource(), StringArgumentType.getString(context, "skill"), IntegerArgumentType.getInteger(context, "level")))))))
                .then(Commands.literal("3")
                        .requires(BoryaCommands::isPlayer)
                        .then(Commands.argument("amount", IntegerArgumentType.integer(1, 1000))
                                .executes(context -> addBoryaTreePoints(
                                        context.getSource(),
                                        IntegerArgumentType.getInteger(context, "amount")
                                )))
                        .then(Commands.literal("mining")
                                .then(Commands.literal("add")
                                        .then(Commands.argument("amount", IntegerArgumentType.integer(1, 1000))
                                                .executes(context -> addBoryaBranchPoints(
                                                        context.getSource(), "mining",
                                                        IntegerArgumentType.getInteger(context, "amount")
                                                )))))
                        .then(Commands.literal("combat")
                                .then(Commands.literal("add")
                                        .then(Commands.argument("amount", IntegerArgumentType.integer(1, 1000))
                                                .executes(context -> addBoryaBranchPoints(
                                                        context.getSource(), "combat",
                                                        IntegerArgumentType.getInteger(context, "amount")
                                                ))))))
                .then(Commands.literal("tree")
                        .requires(BoryaCommands::isPlayer)
                        .executes(context -> showBoryaTree(context.getSource()))
                        .then(Commands.literal("add")
                                .then(Commands.argument("amount", IntegerArgumentType.integer(1, 1000))
                                        .executes(context -> addBoryaTreePoints(
                                                context.getSource(),
                                                IntegerArgumentType.getInteger(context, "amount")
                                        )))))
                .then(Commands.literal("level")
                        .requires(BoryaCommands::isPlayer)
                        .executes(context -> showBoryaLevel(context.getSource()))
                        .then(Commands.literal("add")
                                .then(Commands.argument("amount", IntegerArgumentType.integer(1, 100))
                                        .executes(context -> addBoryaLevels(
                                                context.getSource(),
                                                IntegerArgumentType.getInteger(context, "amount")
                                        ))))
                        .then(Commands.literal("set")
                                .then(Commands.argument("level", IntegerArgumentType.integer(1, 100))
                                        .executes(context -> setBoryaLevel(
                                                context.getSource(),
                                                IntegerArgumentType.getInteger(context, "level")
                                        )))))
                .then(Commands.literal("transfer")
                        .requires(BoryaCommands::isPlayer)
                        .then(Commands.argument("player", EntityArgument.player())
                                .executes(context -> transferOwner(
                                        context.getSource(),
                                        EntityArgument.getPlayer(context, "player")
                                ))))
                .then(Commands.literal("order")
                        .requires(BoryaCommands::isPlayer)
                        .then(Commands.literal("add")
                                .then(Commands.argument("description", StringArgumentType.greedyString())
                                        .executes(context -> addOrder(
                                                context.getSource(),
                                                StringArgumentType.getString(context, "description")
                                        ))))
                        .then(Commands.literal("list")
                                .executes(context -> listOrders(context.getSource())))
                        .then(Commands.literal("cancel")
                                .then(Commands.argument("id", LongArgumentType.longArg(1L))
                                        .executes(context -> cancelOrder(
                                                context.getSource(),
                                                LongArgumentType.getLong(context, "id")
                                        ))))
                        .then(Commands.literal("start")
                                .then(Commands.argument("id", LongArgumentType.longArg(1L))
                                        .executes(context -> updateOrder(
                                                context.getSource(), LongArgumentType.getLong(context, "id"), "IN_PROGRESS", -1))))
                        .then(Commands.literal("pause")
                                .then(Commands.argument("id", LongArgumentType.longArg(1L))
                                        .executes(context -> updateOrder(
                                                context.getSource(), LongArgumentType.getLong(context, "id"), "PAUSED", -1))))
                        .then(Commands.literal("complete")
                                .then(Commands.argument("id", LongArgumentType.longArg(1L))
                                        .executes(context -> updateOrder(
                                                context.getSource(), LongArgumentType.getLong(context, "id"), "COMPLETED", 100))))
                        .then(Commands.literal("progress")
                                .then(Commands.argument("id", LongArgumentType.longArg(1L))
                                        .then(Commands.argument("percent", IntegerArgumentType.integer(0, 100))
                                                .executes(context -> updateOrder(
                                                        context.getSource(),
                                                        LongArgumentType.getLong(context, "id"),
                                                        "IN_PROGRESS",
                                                        IntegerArgumentType.getInteger(context, "percent")
                                                )))))
                        .then(Commands.literal("dispatch")
                                .then(Commands.argument("id", LongArgumentType.longArg(1L))
                                        .then(Commands.literal("wood")
                                                .executes(context -> dispatchWoodOrder(
                                                        context.getSource(),
                                                        LongArgumentType.getLong(context, "id")
                                                )))
                                        .then(Commands.literal("food")
                                                .executes(context -> dispatchFoodOrder(
                                                        context.getSource(),
                                                        LongArgumentType.getLong(context, "id")
                                                ))))))
                .then(Commands.literal("supplies")
                        .requires(BoryaCommands::isPlayer)
                        .executes(context -> showSupplies(context.getSource())))
                .then(Commands.literal("restock")
                        .requires(BoryaCommands::isPlayer)
                        .then(Commands.literal("decline")
                                .then(Commands.argument("category", StringArgumentType.word())
                                        .suggests((context, builder) -> SharedSuggestionProvider.suggest(
                                                ResourceMonitor.categoryIds(), builder))
                                        .executes(context -> setRestockDecision(
                                                context.getSource(),
                                                StringArgumentType.getString(context, "category"),
                                                true))))
                        .then(Commands.literal("allow")
                                .then(Commands.argument("category", StringArgumentType.word())
                                        .suggests((context, builder) -> SharedSuggestionProvider.suggest(
                                                ResourceMonitor.categoryIds(), builder))
                                        .executes(context -> setRestockDecision(
                                                context.getSource(),
                                                StringArgumentType.getString(context, "category"),
                                                false))))
                        .then(Commands.literal("threshold")
                                .then(Commands.argument("category", StringArgumentType.word())
                                        .suggests((context, builder) -> SharedSuggestionProvider.suggest(
                                                ResourceMonitor.categoryIds(), builder))
                                        .then(Commands.argument("amount", IntegerArgumentType.integer(0, 100000))
                                                .executes(context -> setResourceThreshold(
                                                        context.getSource(),
                                                        StringArgumentType.getString(context, "category"),
                                                        IntegerArgumentType.getInteger(context, "amount")
                                                ))))))
                .then(Commands.literal("helper")
                        .requires(BoryaCommands::isPlayer)
                        .executes(context -> listHelpers(context.getSource()))
                        .then(Commands.argument("player", EntityArgument.player())
                                .then(Commands.literal("orders")
                                        .then(Commands.argument("allowed", BoolArgumentType.bool())
                                                .executes(context -> setHelperOrdersPermission(
                                                        context.getSource(),
                                                        EntityArgument.getPlayer(context, "player"),
                                                        BoolArgumentType.getBool(context, "allowed")
                                                ))))))
                .then(Commands.literal("integrations")
                        .requires(BoryaCommands::isPlayer)
                        .executes(context -> showIntegrations(context.getSource())))
                .then(Commands.literal("integration")
                        .requires(BoryaCommands::isPlayer)
                        .then(Commands.argument("integration", StringArgumentType.word())
                                .suggests((context, builder) -> SharedSuggestionProvider.suggest(
                                        IntegrationManager.definitions().stream()
                                                .map(IntegrationManager.IntegrationDefinition::id).toList(), builder))
                                .then(Commands.literal("skill")
                                        .then(Commands.argument("skill", StringArgumentType.word())
                                                .suggests((context, builder) -> {
                                                    String integrationId = StringArgumentType.getString(context, "integration");
                                                    return SharedSuggestionProvider.suggest(
                                                            dev.boryaplus.compat.IntegrationSkillCatalog.skillsFor(integrationId)
                                                                    .stream().map(dev.boryaplus.compat.IntegrationSkillCatalog.SkillDefinition::id).toList(),
                                                            builder);
                                                })
                                                .then(Commands.literal("set")
                                                        .then(Commands.argument("level", IntegerArgumentType.integer(0, 100))
                                                                .executes(context -> setIntegrationSkillLevel(
                                                                        context.getSource(),
                                                                        StringArgumentType.getString(context, "integration"),
                                                                        StringArgumentType.getString(context, "skill"),
                                                                        IntegerArgumentType.getInteger(context, "level")))))
                                                .then(Commands.literal("add")
                                                        .then(Commands.argument("levels", IntegerArgumentType.integer(1, 100))
                                                                .executes(context -> addIntegrationSkillLevels(
                                                                        context.getSource(),
                                                                        StringArgumentType.getString(context, "integration"),
                                                                        StringArgumentType.getString(context, "skill"),
                                                                        IntegerArgumentType.getInteger(context, "levels")))))))))
                .then(Commands.literal("production")
                        .requires(BoryaCommands::isPlayer)
                        .executes(context -> showCreateProduction(context.getSource())))
                .then(Commands.literal("train")
                        .requires(BoryaCommands::isPlayer)
                        .then(Commands.literal("board")
                                .executes(context -> boardBoryaTrain(context.getSource())))
                        .then(Commands.literal("leave")
                                .executes(context -> leaveBoryaTrain(context.getSource())))
                        .then(Commands.literal("status")
                                .executes(context -> showBoryaTrainStatus(context.getSource()))))
                .then(Commands.literal("flight")
                        .requires(BoryaCommands::isPlayer)
                        .then(Commands.literal("board")
                                .executes(context -> boardBoryaAircraft(context.getSource())))
                        .then(Commands.literal("leave")
                                .executes(context -> leaveBoryaAircraft(context.getSource())))
                        .then(Commands.literal("status")
                                .executes(context -> showBoryaAircraftStatus(context.getSource()))))
                .then(Commands.literal("create")
                        .requires(BoryaCommands::isPlayer)
                        .executes(context -> showCreateSkills(context.getSource()))
                        .then(Commands.literal("skills")
                                .executes(context -> showCreateSkills(context.getSource())))
                        .then(Commands.literal("skill")
                                .then(Commands.argument("skill", StringArgumentType.word())
                                        .suggests((context, builder) -> SharedSuggestionProvider.suggest(
                                                dev.boryaplus.compat.IntegrationSkillCatalog.skillsFor(IntegrationManager.CREATE)
                                                        .stream().map(dev.boryaplus.compat.IntegrationSkillCatalog.SkillDefinition::id).toList(),
                                                builder))
                                        .executes(context -> showCreateSkill(context.getSource(),
                                                StringArgumentType.getString(context, "skill")))))
                        .then(Commands.literal("recipe")
                                .then(Commands.argument("item", StringArgumentType.word())
                                        .suggests((context, builder) -> SharedSuggestionProvider.suggest(
                                                BuiltInRegistries.ITEM.keySet().stream()
                                                        .map(ResourceLocation::toString)
                                                        .filter(id -> !CreateRecipeCatalog.isProtectedRareItem(id)), builder))
                                        .executes(context -> showCreateRecipesForItem(
                                                context.getSource(), StringArgumentType.getString(context, "item")))))
                        .then(Commands.literal("gather")
                                .then(Commands.argument("output", StringArgumentType.word())
                                        .suggests((context, builder) -> SharedSuggestionProvider.suggest(
                                                BuiltInRegistries.ITEM.keySet().stream().map(ResourceLocation::toString)
                                                        .filter(id -> !CreateRecipeCatalog.isProtectedRareItem(id)), builder))
                                        .then(Commands.argument("batches", IntegerArgumentType.integer(1, 64))
                                                .executes(context -> planCreateMaterialGathering(
                                                        context.getSource(),
                                                        StringArgumentType.getString(context, "output"),
                                                        IntegerArgumentType.getInteger(context, "batches"))))))
                        .then(Commands.literal("crafter")
                                .then(Commands.literal("check")
                                        .then(Commands.argument("x", IntegerArgumentType.integer())
                                                .then(Commands.argument("y", IntegerArgumentType.integer())
                                                        .then(Commands.argument("z", IntegerArgumentType.integer())
                                                                .then(Commands.argument("recipe", StringArgumentType.string())
                                                                        .executes(context -> inspectCreateCrafterRecipe(
                                                                                context.getSource(),
                                                                                IntegerArgumentType.getInteger(context, "x"),
                                                                                IntegerArgumentType.getInteger(context, "y"),
                                                                                IntegerArgumentType.getInteger(context, "z"),
                                                                                StringArgumentType.getString(context, "recipe")))))))))
                        .then(Commands.literal("jobs")
                                .executes(context -> listCreateMachineJobs(context.getSource())))
                        .then(Commands.literal("plan")
                                .then(Commands.literal("list")
                                        .executes(context -> listCreateProductionPlans(context.getSource())))
                                .then(Commands.literal("cancel")
                                        .then(Commands.argument("planId", LongArgumentType.longArg(1))
                                                .executes(context -> cancelCreateProductionPlan(
                                                        context.getSource(), LongArgumentType.getLong(context, "planId"))))))
                        .then(Commands.literal("press")
                                .then(Commands.argument("slot", IntegerArgumentType.integer(0, 255))
                                        .then(Commands.argument("amount", IntegerArgumentType.integer(1, 64))
                                                .executes(context -> feedCreatePress(
                                                        context.getSource(),
                                                        IntegerArgumentType.getInteger(context, "slot"),
                                                        IntegerArgumentType.getInteger(context, "amount"))))))
                        .then(Commands.literal("mill")
                                .then(Commands.argument("slot", IntegerArgumentType.integer(0, 255))
                                        .then(Commands.argument("amount", IntegerArgumentType.integer(1, 64))
                                                .executes(context -> feedCreateMillstone(
                                                        context.getSource(),
                                                        IntegerArgumentType.getInteger(context, "slot"),
                                                        IntegerArgumentType.getInteger(context, "amount"))))))
                        .then(Commands.literal("mix")
                                .then(Commands.argument("slot", IntegerArgumentType.integer(0, 255))
                                        .then(Commands.argument("amount", IntegerArgumentType.integer(1, 64))
                                                .executes(context -> feedCreateMixer(
                                                        context.getSource(),
                                                        IntegerArgumentType.getInteger(context, "slot"),
                                                        IntegerArgumentType.getInteger(context, "amount"))))))
                        .then(Commands.literal("order")
                                .then(Commands.literal("list")
                                        .executes(context -> listCreateMaterialOrders(context.getSource())))
                                .then(Commands.literal("cancel")
                                        .then(Commands.argument("orderId", LongArgumentType.longArg(1))
                                                .executes(context -> cancelCreateMaterialOrder(
                                                        context.getSource(),
                                                        LongArgumentType.getLong(context, "orderId")))))
                                .then(Commands.literal("add")
                                        .then(Commands.argument("item", StringArgumentType.word())
                                                .suggests((context, builder) -> SharedSuggestionProvider.suggest(
                                                        BuiltInRegistries.ITEM.keySet().stream().map(ResourceLocation::toString), builder))
                                                .then(Commands.argument("amount", IntegerArgumentType.integer(1, 100000))
                                                        .executes(context -> addCreateMaterialOrder(
                                                                context.getSource(),
                                                                StringArgumentType.getString(context, "item"),
                                                                IntegerArgumentType.getInteger(context, "amount")))))))
                        .then(Commands.literal("xp")
                                .then(Commands.literal("add")
                                        .then(Commands.argument("skill", StringArgumentType.word())
                                                .suggests((context, builder) -> SharedSuggestionProvider.suggest(
                                                        dev.boryaplus.compat.IntegrationSkillCatalog.skillsFor(IntegrationManager.CREATE)
                                                                .stream().map(dev.boryaplus.compat.IntegrationSkillCatalog.SkillDefinition::id).toList(),
                                                        builder))
                                                .then(Commands.argument("amount", IntegerArgumentType.integer(1, 100000))
                                                        .executes(context -> addCreateSkillExperience(
                                                                context.getSource(),
                                                                StringArgumentType.getString(context, "skill"),
                                                                IntegerArgumentType.getInteger(context, "amount"))))))))
                .then(Commands.literal("settings")
                        .requires(BoryaCommands::isPlayer)
                        .executes(context -> showSettings(context.getSource())))
                .then(Commands.literal("mode")
                        .requires(BoryaCommands::isPlayer)
                        .then(Commands.argument("mode", StringArgumentType.word())
                                .suggests((context, builder) -> SharedSuggestionProvider.suggest(
                                        new String[]{"reserved", "lively", "talkative"}, builder))
                                .executes(context -> setMode(
                                        context.getSource(),
                                        StringArgumentType.getString(context, "mode")
                                )))
                        .executes(context -> showSettings(context.getSource())))
                .then(Commands.literal("jokes")
                        .requires(BoryaCommands::isPlayer)
                        .then(Commands.argument("enabled", BoolArgumentType.bool())
                                .executes(context -> setJokes(
                                        context.getSource(),
                                        BoolArgumentType.getBool(context, "enabled")
                                ))))
                .then(Commands.literal("suggestions")
                        .requires(BoryaCommands::isPlayer)
                        .then(Commands.argument("enabled", BoolArgumentType.bool())
                                .executes(context -> setSuggestions(
                                        context.getSource(),
                                        BoolArgumentType.getBool(context, "enabled")
                                )))));
    }

    private static boolean isPlayer(CommandSourceStack source) {
        return source.getEntity() instanceof ServerPlayer;
    }

    private static int showSkills(CommandSourceStack source) {
        BoryaWorldData data = BoryaWorldData.get(source.getServer());
        source.sendSuccess(() -> Component.literal("Навыки Бори:"), false);
        for (String id : BoryaWorldData.skillIds()) {
            int level = data.getSkillLevel(id);
            int xp = data.getSkillExperience(id);
            int needed = data.getSkillExperienceToNextLevel(id);
            source.sendSuccess(() -> Component.literal(
                    BoryaWorldData.skillDisplayName(id) + ": " + level + "/100"
                            + (needed > 0 ? " • опыт " + xp + "/" + needed : " • максимум")
            ), false);
        }
        return 1;
    }

    private static int showSkill(CommandSourceStack source, String id) {
        if (!BoryaWorldData.skillIds().contains(id)) {
            source.sendFailure(Component.literal("Неизвестный навык. Используй /borya skills."));
            return 0;
        }
        BoryaWorldData data = BoryaWorldData.get(source.getServer());
        source.sendSuccess(() -> Component.literal(
                BoryaWorldData.skillDisplayName(id) + ": уровень " + data.getSkillLevel(id)
                        + "/100, опыт " + data.getSkillExperience(id) + "/"
                        + data.getSkillExperienceToNextLevel(id)
        ), false);
        return 1;
    }

    private static int changeSkill(CommandSourceStack source, String id, int levels) {
        ServerPlayer player = source.getPlayer();
        if (player == null) return 0;
        BoryaWorldData data = BoryaWorldData.get(source.getServer());
        if (!data.isOwner(player.getUUID())) {
            source.sendFailure(Component.literal("Прокачивать навыки командами может только владелец мира."));
            return 0;
        }
        int result = data.addSkillLevels(id, levels);
        source.sendSuccess(() -> Component.literal(
                BoryaWorldData.skillDisplayName(id) + ": теперь уровень " + result + "/100."
        ), false);
        return result;
    }

    private static int setSkill(CommandSourceStack source, String id, int level) {
        ServerPlayer player = source.getPlayer();
        if (player == null) return 0;
        BoryaWorldData data = BoryaWorldData.get(source.getServer());
        if (!data.isOwner(player.getUUID())) {
            source.sendFailure(Component.literal("Прокачивать навыки командами может только владелец мира."));
            return 0;
        }
        data.setSkillLevel(id, level);
        source.sendSuccess(() -> Component.literal(
                BoryaWorldData.skillDisplayName(id) + ": установлен уровень " + data.getSkillLevel(id) + "/100."
        ), false);
        return data.getSkillLevel(id);
    }

    private static int showBoryaTree(CommandSourceStack source) {
        net.donila.friend.skills.BoryaProgress.боряЕсть(source.getLevel());
        int points = net.donila.friend.skills.BoryaProgress.очки();
        source.sendSuccess(() -> Component.literal(
                "Свободные очки главного дерева навыков Бори: " + points
        ), false);
        return points;
    }

    private static int addBoryaTreePoints(CommandSourceStack source, int amount) {
        ServerPlayer player = source.getPlayer();
        if (player == null) return 0;
        BoryaWorldData data = BoryaWorldData.get(source.getServer());
        if (!data.isOwner(player.getUUID())) {
            source.sendFailure(Component.literal("Выдавать очки главного дерева навыков может только владелец мира."));
            return 0;
        }
        net.donila.friend.skills.BoryaProgress.боряЕсть(source.getLevel());
        int before = net.donila.friend.skills.BoryaProgress.очки();
        int after = net.donila.friend.skills.BoryaProgress.добавитьОчки(amount);
        int gained = after - before;
        source.sendSuccess(() -> Component.literal(
                "Боре добавлено очков главного дерева: " + gained + ". Свободно очков: " + after + ". Открой дерево клавишей K."
        ), false);
        return gained;
    }

    private static int addBoryaBranchPoints(CommandSourceStack source, String branch, int amount) {
        ServerPlayer player = source.getPlayer();
        if (player == null) return 0;
        BoryaWorldData data = BoryaWorldData.get(source.getServer());
        if (!data.isOwner(player.getUUID())) {
            source.sendFailure(Component.literal("Выдавать очки веток навыков может только владелец мира."));
            return 0;
        }
        net.donila.friend.skills.BoryaProgress.боряЕсть(source.getLevel());
        int after = "mining".equals(branch)
                ? net.donila.friend.skills.BoryaProgress.добавитьОчкиШахты(amount)
                : net.donila.friend.skills.BoryaProgress.добавитьОчкиБоя(amount);
        String label = "mining".equals(branch) ? "шахтёрского дела" : "боевого дела";
        source.sendSuccess(() -> Component.literal(
                "Боре добавлено очков " + label + ": " + amount + ". Всего свободно: " + after + "."
        ), false);
        return amount;
    }

    private static int showBoryaLevel(CommandSourceStack source) {
        BoryaWorldData data = BoryaWorldData.get(source.getServer());
        int level = data.getBoryaLevel();
        source.sendSuccess(() -> Component.literal("Текущий уровень прокачки Бори: " + level + " / 100."), false);
        return level;
    }

    private static int addBoryaLevels(CommandSourceStack source, int amount) {
        ServerPlayer player = source.getPlayer();
        if (player == null) return 0;
        BoryaWorldData data = BoryaWorldData.get(source.getServer());
        if (!data.isOwner(player.getUUID())) {
            source.sendFailure(Component.literal("Выдавать уровни Боре может только главный игрок мира."));
            return 0;
        }
        int before = data.getBoryaLevel();
        int after = data.addBoryaLevels(amount);
        int gained = after - before;
        source.sendSuccess(() -> Component.literal(
                gained > 0
                        ? "Боре выдано уровней: " + gained + ". Теперь его уровень — " + after + " / 100."
                        : "У Бори уже максимальный уровень: 100."
        ), false);
        return gained;
    }

    private static int setBoryaLevel(CommandSourceStack source, int level) {
        ServerPlayer player = source.getPlayer();
        if (player == null) return 0;
        BoryaWorldData data = BoryaWorldData.get(source.getServer());
        if (!data.isOwner(player.getUUID())) {
            source.sendFailure(Component.literal("Менять уровень Бори может только главный игрок мира."));
            return 0;
        }
        data.setBoryaLevel(level);
        source.sendSuccess(() -> Component.literal(
                "Уровень прокачки Бори установлен: " + data.getBoryaLevel() + " / 100."
        ), false);
        return data.getBoryaLevel();
    }

    private static int showOwner(CommandSourceStack source) {
        MinecraftServer server = source.getServer();
        BoryaWorldData data = BoryaWorldData.get(server);
        UUID ownerId = data.getOwnerId();

        if (ownerId == null) {
            source.sendFailure(Component.literal(
                    "Главный игрок Бори ещё не назначен. Первый вошедший игрок станет владельцем."
            ));
            return 0;
        }

        ServerPlayer onlineOwner = server.getPlayerList().getPlayer(ownerId);
        String ownerName = onlineOwner != null
                ? onlineOwner.getGameProfile().getName()
                : data.getPlayerMemory(ownerId).getLastKnownName();
        if (ownerName == null || ownerName.isBlank()) {
            ownerName = ownerId.toString();
        }

        final String displayName = ownerName;
        String status = onlineOwner != null ? "в сети" : "не в сети";
        source.sendSuccess(() -> Component.literal(
                "Главный игрок Бори: " + displayName + " (" + status + ")."
        ), false);
        return 1;
    }

    private static int transferOwner(CommandSourceStack source, ServerPlayer target) {
        if (!(source.getEntity() instanceof ServerPlayer sender)) {
            source.sendFailure(Component.literal(
                    "Передать роль главного игрока может только игрок-владелец."
            ));
            return 0;
        }

        BoryaWorldData data = BoryaWorldData.get(source.getServer());
        if (!data.isOwner(sender.getUUID())) {
            source.sendFailure(Component.literal(
                    "Только текущий главный игрок может передать эту роль."
            ));
            return 0;
        }
        if (sender.getUUID().equals(target.getUUID())) {
            source.sendFailure(Component.literal("Ты уже главный игрок Бори."));
            return 0;
        }

        data.registerPlayer(target.getUUID(), target.getGameProfile().getName());
        if (!data.transferOwner(target.getUUID())) {
            source.sendFailure(Component.literal(
                    "Не удалось передать роль. Данные игрока не найдены."
            ));
            return 0;
        }

        String targetName = target.getGameProfile().getName();
        source.sendSuccess(() -> Component.literal(
                "Роль главного игрока Бори передана игроку " + targetName + "."
        ), false);
        target.sendSystemMessage(Component.literal(
                "Теперь ты главный игрок Бори. Твои права и настройки сохранены в этом мире."
        ));
        return 1;
    }

    private static int inspectCreateCrafterRecipe(
            CommandSourceStack source, int x, int y, int z, String recipeId
    ) {
        ServerPlayer player = source.getPlayer();
        if (player == null) return 0;
        ResourceLocation id = ResourceLocation.tryParse(recipeId);
        if (id == null) {
            source.sendFailure(Component.literal("Некорректный ID рецепта: " + recipeId));
            return 0;
        }
        var result = CreateCrafterRecipeMatcher.inspect(
                player.serverLevel(), player, new BlockPos(x, y, z), id);
        if (!result.valid()) {
            source.sendFailure(Component.literal("Mechanical Crafter: " + result.reason()));
            return 0;
        }
        source.sendSuccess(() -> Component.literal(
                "Mechanical Crafter: совпадение подтверждено. Ячеек ингредиентов: "
                        + result.ingredientCellCount()
                        + "; зеркально: " + (result.mirrored() ? "да" : "нет")
                        + "; установить заглушки: " + result.requiredCoverCrafterIds().size()
                        + "; снять заглушки: " + result.requiredUncoverCrafterIds().size()
                        + "; недостающих ингредиентов: " + result.missingIngredientCrafterIds().size()
                        + ". Проверка только читает структуру — предметы не перемещались, крафт не запускался."
        ), false);
        return 1;
    }

    private static int showCreateRecipesForItem(CommandSourceStack source, String itemId) {
        if (!IntegrationManager.isInstalled(IntegrationManager.CREATE)) {
            source.sendFailure(Component.literal("Create не установлен. Остальные функции Borya Plus продолжают работать."));
            return 0;
        }
        ResourceLocation id = ResourceLocation.tryParse(itemId);
        if (id == null || !BuiltInRegistries.ITEM.containsKey(id)) {
            source.sendFailure(Component.literal("Неизвестный предмет: " + itemId));
            return 0;
        }
        var lookup = CreateRecipeCatalog.findRecipesProducing(source.getLevel(), id, 12);
        if (!lookup.available()) {
            source.sendFailure(Component.literal(lookup.message()));
            return 0;
        }
        String itemName = BuiltInRegistries.ITEM.get(id).getDescription().getString();
        source.sendSuccess(() -> Component.literal("Рецепты Create, производящие " + itemName + " (" + id + "):"), false);
        for (CreateRecipeCatalog.RecipeView recipe : lookup.recipes()) {
            source.sendSuccess(() -> Component.literal(recipe.category() + " • " + recipe.recipeId()
                    + " | вход: " + recipe.inputs() + " | выход: " + recipe.outputs()
                    + " | " + recipe.details()), false);
        }
        if (lookup.recipes().isEmpty()) {
            source.sendSuccess(() -> Component.literal(lookup.message()), false);
        } else {
            source.sendSuccess(() -> Component.literal(
                    "Это проверка каталога, не запуск механизма: предметы и блоки мира не изменялись."), false);
        }
        return lookup.recipes().size();
    }

    private static int showCreateProduction(CommandSourceStack source) {
        ServerPlayer player = source.getPlayer();
        if (player == null) return 0;

        BoryaEntity borya = ResourceMonitor.findBorya(source.getServer());
        net.minecraft.server.level.ServerLevel level =
                borya == null ? player.serverLevel() : (net.minecraft.server.level.ServerLevel) borya.level();
        net.minecraft.core.BlockPos center =
                borya == null ? player.blockPosition() : borya.blockPosition();
        CreateRecipeCatalog.Snapshot snapshot = CreateRecipeCatalog.inspect(level, center, 8);
        if (!snapshot.installed()) {
            source.sendFailure(Component.literal("Create не установлен. Остальные функции Borya Plus продолжают работать."));
            return 0;
        }
        if (!snapshot.available()) {
            source.sendFailure(Component.literal(snapshot.message()));
            return 0;
        }

        source.sendSuccess(() -> Component.literal(
                "Create: производственных рецептов — " + snapshot.totalRecipes()
                        + "; типов обработки — " + snapshot.activeTypes()
                        + "; станций рядом — " + snapshot.stationCount() + "."
        ), false);

        for (CreateRecipeCatalog.RecipeView recipe : snapshot.recipes()) {
            String line = recipe.category() + " • " + recipe.recipeId()
                    + " | вход: " + recipe.inputs()
                    + " | выход: " + recipe.outputs()
                    + " | " + recipe.details();
            source.sendSuccess(() -> Component.literal(line), false);
        }
        for (CreateRecipeCatalog.StationView station : snapshot.stations()) {
            source.sendSuccess(() -> Component.literal(
                    station.name() + " [" + station.role() + "] • " + station.coordinates()
                            + " • " + station.status()
            ), false);
        }
        CreateRecipeCatalog.StorageSnapshot storage = CreateRecipeCatalog.inspectNearbyVaults(level, center, source.getPlayer());
        if (storage.available()) {
            source.sendSuccess(() -> Component.literal(
                    "Хранилища Create: " + storage.vaults() + " подключённых хранилищ рядом."
            ), false);
            for (CreateRecipeCatalog.StorageItem item : storage.items()) {
                String line = (item.protectedRare() ? "Защищено от изъятия • " : "")
                        + item.itemId() + " ×" + item.count();
                source.sendSuccess(() -> Component.literal(line), false);
            }
            if (storage.items().isEmpty()) {
                source.sendSuccess(() -> Component.literal(storage.message().isEmpty()
                        ? "В найденных хранилищах предметов нет." : storage.message()), false);
            }
        }
        BoryaWorldData worldData = BoryaWorldData.get(source.getServer());
        long activePressJobs = worldData.getCreatePressJobs().stream()
                .filter(BoryaWorldData.CreatePressJob::isOpen).count();
        long activeMillstoneJobs = worldData.getCreateMillstoneJobs().stream()
                .filter(BoryaWorldData.CreateMillstoneJob::isOpen).count();
        long activeMixerJobs = worldData.getCreateMixerJobs().stream()
                .filter(BoryaWorldData.CreateMixerJob::isOpen).count();
        long activeSawJobs = worldData.getCreateSawJobs().stream()
                .filter(BoryaWorldData.CreateSawJob::isOpen).count();
        long activeDeployerJobs = worldData.getCreateDeployerJobs().stream()
                .filter(BoryaWorldData.CreateDeployerJob::isOpen).count();
        long activeProductionPlans = worldData.getOpenCreateProductionPlans().size();
        source.sendSuccess(() -> Component.literal(
                "Автоматические задания: производственные планы — " + activeProductionPlans
                        + "; циклы пресса — " + activePressJobs
                        + "; задания мельницы — " + activeMillstoneJobs
                        + "; задания миксера/компактирующего пресса — " + activeMixerJobs
                        + "; задания пилы — " + activeSawJobs
                        + "; задания деплойера — " + activeDeployerJobs
                        + ". Просмотр планов: /borya create plan list; отмена ожидающего плана: /borya create plan cancel <id>."
        ), false);
        return snapshot.totalRecipes() + snapshot.stationCount();
    }


    private static int setIntegrationSkillLevel(
            CommandSourceStack source, String integrationId, String skillId, int level
    ) {
        ServerPlayer player = source.getPlayer();
        if (player == null) return 0;
        BoryaWorldData worldData = BoryaWorldData.get(source.getServer());
        if (!worldData.isOwner(player.getUUID())) {
            source.sendFailure(Component.literal("Изменять уровни навыков интеграций может только владелец мира."));
            return 0;
        }
        var definition = IntegrationManager.find(integrationId).orElse(null);
        if (definition == null || !dev.boryaplus.compat.IntegrationSkillCatalog.contains(integrationId, skillId)) {
            source.sendFailure(Component.literal("Неизвестная интеграция или навык: " + integrationId + "/" + skillId));
            return 0;
        }
        if (!IntegrationManager.isInstalled(integrationId)) {
            source.sendFailure(Component.literal(definition.displayName() + " не установлен. Уровень не изменён."));
            return 0;
        }
        var progress = IntegrationManager.setBranchSkillLevel(
                source.getServer(), integrationId, skillId, level);
        source.sendSuccess(() -> Component.literal("Боре установлен уровень навыка "
                + definition.displayName() + " / " + skillId + ": "
                + progress.level() + "/100. Частичный опыт сброшен."), false);
        return 1;
    }

    private static int addIntegrationSkillLevels(
            CommandSourceStack source, String integrationId, String skillId, int levels
    ) {
        ServerPlayer player = source.getPlayer();
        if (player == null) return 0;
        BoryaWorldData worldData = BoryaWorldData.get(source.getServer());
        if (!worldData.isOwner(player.getUUID())) {
            source.sendFailure(Component.literal("Изменять уровни навыков интеграций может только владелец мира."));
            return 0;
        }
        var definition = IntegrationManager.find(integrationId).orElse(null);
        if (definition == null || !IntegrationSkillCatalog.contains(integrationId, skillId)) {
            source.sendFailure(Component.literal("Неизвестная интеграция или навык: " + integrationId + "/" + skillId));
            return 0;
        }
        if (!IntegrationManager.isInstalled(integrationId)) {
            source.sendFailure(Component.literal(definition.displayName() + " не установлен. Уровень не изменён."));
            return 0;
        }
        var current = IntegrationManager.getSkillProgress(source.getServer(), integrationId, skillId);
        int targetLevel = Math.min(dev.boryaplus.compat.IntegrationSkillProgressRules.MAX_LEVEL, current.level() + levels);
        var progress = IntegrationManager.setBranchSkillLevel(
                source.getServer(), integrationId, skillId, targetLevel);
        source.sendSuccess(() -> Component.literal("Уровень навыка "
                + definition.displayName() + " / " + skillId + " повышен до "
                + progress.level() + "/100."), false);
        return 1;
    }

    private static int showCreateSkills(CommandSourceStack source) {
        MinecraftServer server = source.getServer();
        if (!IntegrationManager.isInstalled(IntegrationManager.CREATE)) {
            source.sendFailure(Component.literal("Create не установлен. Ветка навыков останется сохранённой, но сейчас недоступна."));
            return 0;
        }
        source.sendSuccess(() -> Component.literal("Навыки Бори в Create:"), false);
        for (var skill : dev.boryaplus.compat.IntegrationSkillCatalog.skillsFor(IntegrationManager.CREATE)) {
            var progress = IntegrationManager.getSkillProgress(server, IntegrationManager.CREATE, skill.id());
            String line = skill.displayName() + " (" + skill.id() + "): уровень "
                    + progress.level() + ", опыт " + progress.experience() + "/"
                    + progress.experienceToNextLevel() + ". " + skill.description();
            source.sendSuccess(() -> Component.literal(line), false);
        }
        source.sendSuccess(() -> Component.literal(
                "Тестовая выдача опыта: /borya create xp add <skill> <amount>. Обычный опыт должен начисляться за реальные действия Бори."
        ), false);
        return 4;
    }

    private static int showCreateSkill(CommandSourceStack source, String skillId) {
        var definition = dev.boryaplus.compat.IntegrationSkillCatalog.skillsFor(IntegrationManager.CREATE)
                .stream().filter(skill -> skill.id().equals(skillId)).findFirst().orElse(null);
        if (definition == null) {
            source.sendFailure(Component.literal("Неизвестный навык Create: " + skillId));
            return 0;
        }
        var progress = IntegrationManager.getSkillProgress(source.getServer(), IntegrationManager.CREATE, skillId);
        source.sendSuccess(() -> Component.literal(definition.displayName() + ": уровень "
                + progress.level() + ", опыт " + progress.experience() + "/"
                + progress.experienceToNextLevel() + ". " + definition.description()), false);
        return 1;
    }

    private static int addCreateSkillExperience(CommandSourceStack source, String skillId, int amount) {
        ServerPlayer player = source.getPlayer();
        if (player == null) return 0;
        BoryaWorldData worldData = BoryaWorldData.get(source.getServer());
        if (!worldData.isOwner(player.getUUID())) {
            source.sendFailure(Component.literal("Выдавать опыт навыков Create может только владелец мира."));
            return 0;
        }
        if (!IntegrationManager.isInstalled(IntegrationManager.CREATE)) {
            source.sendFailure(Component.literal("Нельзя выдать опыт Create: мод не установлен."));
            return 0;
        }
        if (!dev.boryaplus.compat.IntegrationSkillCatalog.contains(IntegrationManager.CREATE, skillId)) {
            source.sendFailure(Component.literal("Неизвестный навык Create: " + skillId));
            return 0;
        }
        var progress = IntegrationManager.awardSkillExperience(
                source.getServer(), IntegrationManager.CREATE, skillId, amount);
        source.sendSuccess(() -> Component.literal("Боре добавлено " + amount + " опыта навыка "
                + skillId + ". Теперь уровень " + progress.level() + ", опыт "
                + progress.experience() + "/" + progress.experienceToNextLevel() + "."), false);
        return 1;
    }

    /**
     * Hands a stack from Borya's finite bag to the nearest compatible Create press.
     * Create's own PressingBehaviour performs the actual timed processing.
     */
    private static int feedCreatePress(CommandSourceStack source, int bagSlot, int amount) {
        ServerPlayer player = source.getPlayer();
        if (player == null) return 0;
        if (!IntegrationManager.isInstalled(IntegrationManager.CREATE)) {
            source.sendFailure(Component.literal("Для работы с прессом требуется установленный Create."));
            return 0;
        }
        BoryaEntity borya = ResourceMonitor.findBorya(source.getServer());
        if (borya == null || borya.level() != player.serverLevel()
                || borya.distanceToSqr(player) > 128.0 * 128.0) {
            source.sendFailure(Component.literal("Боря должен быть в том же измерении и не дальше 128 блоков."));
            return 0;
        }
        var result = dev.boryaplus.compat.CreatePressAdapter.feedNearestPress(
                player.serverLevel(), player, borya, bagSlot, amount);
        if (!result.success()) {
            source.sendFailure(Component.literal(result.message()));
            return 0;
        }
        borya.bubble().сказать("Передал " + result.inserted()
                + " предметов механическому прессу Create. Теперь он должен выполнить обработку.");
        source.sendSuccess(() -> Component.literal(
                result.message() + " Координаты пресса: "
                        + result.pressPos().getX() + " " + result.pressPos().getY() + " "
                        + result.pressPos().getZ() + "."
        ), false);
        return result.inserted();
    }

    private static int feedCreateMixer(CommandSourceStack source, int bagSlot, int amount) {
        ServerPlayer player = source.getPlayer();
        if (player == null) return 0;
        if (!IntegrationManager.isInstalled(IntegrationManager.CREATE)) {
            source.sendFailure(Component.literal("Для работы с миксером требуется установленный Create."));
            return 0;
        }
        BoryaEntity borya = ResourceMonitor.findBorya(source.getServer());
        if (borya == null || borya.level() != player.serverLevel()
                || borya.distanceToSqr(player) > 128.0 * 128.0) {
            source.sendFailure(Component.literal("Боря должен быть в том же измерении и не дальше 128 блоков."));
            return 0;
        }
        var result = dev.boryaplus.compat.CreateMixerAdapter.feedNearestMixer(
                player.serverLevel(), player, borya, bagSlot, amount);
        if (!result.success()) {
            source.sendFailure(Component.literal(result.message()));
            return 0;
        }
        borya.bubble().сказать("Подал " + result.inserted()
                + " предметов в Basin под механическим миксером. Прослежу за обработкой и заберу результат.");
        source.sendSuccess(() -> Component.literal(
                result.message() + " Координаты Basin: "
                        + result.basinPos().getX() + " " + result.basinPos().getY() + " "
                        + result.basinPos().getZ() + "."
        ), false);
        return result.inserted();
    }

    private static int feedCreateMillstone(CommandSourceStack source, int bagSlot, int amount) {
        ServerPlayer player = source.getPlayer();
        if (player == null) return 0;
        if (!IntegrationManager.isInstalled(IntegrationManager.CREATE)) {
            source.sendFailure(Component.literal("Для работы с мельницей требуется установленный Create."));
            return 0;
        }
        BoryaEntity borya = ResourceMonitor.findBorya(source.getServer());
        if (borya == null || borya.level() != player.serverLevel()
                || borya.distanceToSqr(player) > 128.0 * 128.0) {
            source.sendFailure(Component.literal("Боря должен быть в том же измерении и не дальше 128 блоков."));
            return 0;
        }
        var result = dev.boryaplus.compat.CreateMillstoneAdapter.feedNearestMillstone(
                player.serverLevel(), player, borya, bagSlot, amount);
        if (!result.success()) {
            source.sendFailure(Component.literal(result.message()));
            return 0;
        }
        borya.bubble().сказать("Подал " + result.inserted()
                + " предметов в мельницу Create. Прослежу за обработкой и заберу результат.");
        source.sendSuccess(() -> Component.literal(
                result.message() + " Координаты мельницы: "
                        + result.millstonePos().getX() + " " + result.millstonePos().getY() + " "
                        + result.millstonePos().getZ() + "."
        ), false);
        return result.inserted();
    }

    /**
     * Turns one unambiguous solid Create recipe into material-fetch orders.
     * Borya gathers from accessible nearby Create Vaults into his finite bag;
     * this does not mine terrain or start machine processing.
     */
    private static int planCreateMaterialGathering(CommandSourceStack source, String outputId, int batches) {
        ServerPlayer player = source.getPlayer();
        if (player == null) return 0;
        if (!IntegrationManager.isInstalled(IntegrationManager.CREATE)) {
            source.sendFailure(Component.literal("Для сбора материалов требуется установленный Create."));
            return 0;
        }
        ResourceLocation output = ResourceLocation.tryParse(outputId);
        if (output == null || !BuiltInRegistries.ITEM.containsKey(output)) {
            source.sendFailure(Component.literal("Неизвестный предмет: " + outputId));
            return 0;
        }
        if (CreateRecipeCatalog.isProtectedRareItem(output.toString())) {
            source.sendFailure(Component.literal("Редкие ресурсы нельзя автоматически заказывать."));
            return 0;
        }

        BoryaEntity borya = ResourceMonitor.findBorya(source.getServer());
        if (borya == null || borya.level() != player.serverLevel()
                || borya.distanceToSqr(player) > 128.0 * 128.0) {
            source.sendFailure(Component.literal("Боря должен быть в том же измерении и не дальше 128 блоков."));
            return 0;
        }

        BoryaWorldData data = BoryaWorldData.get(source.getServer());
        if (!data.canSubmitOrders(player.getUUID())) {
            source.sendFailure(Component.literal(
                    "У тебя нет разрешения создавать поручения Боре. Главный игрок может выдать его командой /borya helper."
            ));
            return 0;
        }

        var plan = CreateRecipeCatalog.planMaterialsForOutput(
                (net.minecraft.server.level.ServerLevel) borya.level(),
                borya.blockPosition(), player, borya, output, batches);
        if (!plan.available()) {
            source.sendFailure(Component.literal(plan.message()));
            return 0;
        }

        var chainPlan = CreateRecipeCatalog.planProductionChain(
                (net.minecraft.server.level.ServerLevel) borya.level(),
                borya.blockPosition(), player, borya, output, batches);
        List<CreateRecipeCatalog.MaterialNeed> orderMaterials =
                chainPlan.available() ? chainPlan.materials() : plan.materials();

        if (!data.canAddCreateMaterialOrders(orderMaterials.size())) {
            source.sendFailure(Component.literal(
                    "В очереди недостаточно места для всего плана материалов. Ни один заказ не добавлен."
            ));
            return 0;
        }

        CreateRecipeCatalog.MaterialNeed automaticNeed = null;
        List<BoryaWorldData.CreateMixerIngredient> automaticMixerIngredients = List.of();
        String automaticStation = "PRESS";
        if (!chainPlan.available() && plan.mixerRecipe() && !plan.materials().isEmpty()
                && plan.materials().size() <= 9 && plan.materials().stream().allMatch(need -> {
                    ResourceLocation id = ResourceLocation.tryParse(need.itemId());
                    return id != null && BuiltInRegistries.ITEM.containsKey(id)
                            && need.amount() <= 64
                            && BuiltInRegistries.ITEM.get(id).getDefaultInstance().getMaxStackSize() >= need.amount();
                })) {
            automaticMixerIngredients = plan.materials().stream()
                    .map(need -> new BoryaWorldData.CreateMixerIngredient(need.itemId(), need.amount()))
                    .toList();
            automaticStation = "MIXER";
        } else if (!chainPlan.available()
                && (plan.pressingRecipe() || plan.millingRecipe()) && plan.materials().size() == 1) {
            CreateRecipeCatalog.MaterialNeed candidate = plan.materials().get(0);
            ResourceLocation candidateId = ResourceLocation.tryParse(candidate.itemId());
            boolean stackFits = candidateId != null && BuiltInRegistries.ITEM.containsKey(candidateId)
                    && candidate.amount() <= 64
                    && BuiltInRegistries.ITEM.get(candidateId).getDefaultInstance().getMaxStackSize()
                    >= candidate.amount();
            if (stackFits) {
                automaticNeed = candidate;
                automaticStation = plan.millingRecipe() ? "MILLSTONE" : "PRESS";
            }
        }

        data.registerPlayer(player.getUUID(), player.getGameProfile().getName());
        BoryaWorldData.CreateProductionPlan productionPlan = null;
        if (chainPlan.available()) {
            BoryaWorldData.CreateProductionStage finalStage = chainPlan.stages().getLast();
            productionPlan = data.addCreateProductionPlan(
                    player.getUUID(), player.getGameProfile().getName(),
                    finalStage.recipeId(), finalStage.outputItemId(),
                    finalStage.ingredients(), finalStage.batches(), finalStage.stationType(),
                    chainPlan.stages(), source.getServer().overworld().getGameTime());
        } else if (automaticStation.equals("MIXER") && !automaticMixerIngredients.isEmpty()) {
            productionPlan = data.addCreateProductionPlan(
                    player.getUUID(), player.getGameProfile().getName(), plan.recipeId(),
                    output.toString(), automaticMixerIngredients,
                    batches, automaticStation, source.getServer().overworld().getGameTime());
        } else if (automaticNeed != null) {
            productionPlan = data.addCreateProductionPlan(
                    player.getUUID(), player.getGameProfile().getName(), plan.recipeId(),
                    output.toString(), automaticNeed.itemId(), automaticNeed.amount(),
                    batches, automaticStation, source.getServer().overworld().getGameTime());
        }
        int created = 0;
        for (CreateRecipeCatalog.MaterialNeed need : orderMaterials) {
            if (CreateRecipeCatalog.isProtectedRareItem(need.itemId())) continue;
            var order = data.addCreateMaterialOrder(
                    player.getUUID(), player.getGameProfile().getName(),
                    need.itemId(), need.amount(), source.getServer().overworld().getGameTime());
            if (order == null) break;
            if (productionPlan != null
                    && !data.attachCreateMaterialOrderToPlan(productionPlan.id(), order.id())) {
                data.cancelCreateMaterialOrder(order.id(), player.getUUID());
                data.cancelCreateProductionPlan(productionPlan.id(), player.getUUID());
                productionPlan = null;
            }
            created++;
            source.sendSuccess(() -> Component.literal(
                    "Заказ Create #" + order.id() + ": " + need.amount() + " × "
                            + need.displayName() + " (в сумке Бори и доступных Vault сейчас: "
                            + need.availableStock() + ")."
            ), false);
        }

        if (created == 0) {
            if (productionPlan != null) data.cancelCreateProductionPlan(productionPlan.id(), player.getUUID());
            source.sendFailure(Component.literal("Не удалось добавить материалы в очередь. Возможно, очередь переполнена."));
            return 0;
        }
        String recipeId = plan.recipeId();
        boolean willAutoProcess = productionPlan != null;
        int productionStageCount = productionPlan == null ? 0 : productionPlan.stages().size();
        boolean multiStagePlan = productionStageCount > 1;
        boolean automaticMixerPlan = productionPlan != null && "MIXER".equals(productionPlan.stationType());
        String automaticStationName = productionPlan == null ? "" : switch (productionPlan.stationType()) {
            case "MILLSTONE" -> "мельницу";
            case "MIXER" -> "механический миксер";
            default -> "механический пресс";
        };
        source.sendSuccess(() -> Component.literal(
                "План сбора создан для " + batches + " циклов рецепта " + recipeId
                        + ". Сначала Боря проверит доступные Create Vault и будет ждать, пока все необходимые материалы окажутся в его мешке. Автоматическая добыча недостающих материалов для этого заказа пока не подключена. "
                        + (willAutoProcess
                        ? (multiStagePlan
                                ? "Боря последовательно выполнит все " + productionStageCount
                                        + " этапа цепочки на подходящих станках Create и передаст промежуточные результаты между ними."
                                : automaticMixerPlan
                                        ? "После сбора всех ингредиентов Боря сам подаст их в ближайший механический миксер и заберёт проверенный результат."
                                        : "После сбора ингредиента Боря сам подаст его в ближайшую " + automaticStationName
                                                + " и заберёт проверенный результат.")
                        : (plan.mechanicalCraftingRecipe()
                                ? "Материалы рассчитаны для Mechanical Crafter. Боря пока не раскладывает матрицу и не запускает механический крафт автоматически."
                                : "Для остальных рецептов материалы будут собраны без автоматического запуска станков."))
        ), false);
        return created;
    }

    private static int addCreateMaterialOrder(CommandSourceStack source, String itemId, int amount) {
        ServerPlayer player = source.getPlayer();
        if (player == null) return 0;
        if (!IntegrationManager.isInstalled(IntegrationManager.CREATE)) {
            source.sendFailure(Component.literal("Для заказов материалов требуется установленный Create."));
            return 0;
        }
        ResourceLocation id = ResourceLocation.tryParse(itemId);
        if (id == null || !BuiltInRegistries.ITEM.containsKey(id)) {
            source.sendFailure(Component.literal("Такого предмета нет в реестре Minecraft: " + itemId));
            return 0;
        }
        if (CreateRecipeCatalog.isProtectedRareItem(id.toString())) {
            source.sendFailure(Component.literal("Редкие ресурсы нельзя заказывать через автоматическую доставку Create."));
            return 0;
        }
        BoryaWorldData data = BoryaWorldData.get(source.getServer());
        if (!data.canSubmitOrders(player.getUUID())) {
            source.sendFailure(Component.literal(
                    "Главный игрок ещё не разрешил тебе создавать поручения. Попроси его включить /borya helper <игрок> orders true."
            ));
            return 0;
        }
        data.registerPlayer(player.getUUID(), player.getGameProfile().getName());
        var order = data.addCreateMaterialOrder(player.getUUID(), player.getGameProfile().getName(),
                id.toString(), amount, source.getServer().overworld().getGameTime());
        if (order == null) {
            source.sendFailure(Component.literal("Не удалось добавить заказ: очередь переполнена или параметры неверны."));
            return 0;
        }
        String itemName = BuiltInRegistries.ITEM.get(id).getDescription().getString();
        source.sendSuccess(() -> Component.literal("Заказ Create #" + order.id() + " записан: "
                + amount + " × " + itemName + ". Боря доставит материалы, когда будет рядом с тобой и найдёт весь заказ в доступном хранилище Create."), false);
        return 1;
    }

    private static int cancelCreateMaterialOrder(CommandSourceStack source, long orderId) {
        ServerPlayer player = source.getPlayer();
        if (player == null) return 0;
        BoryaWorldData data = BoryaWorldData.get(source.getServer());
        if (!data.cancelCreateMaterialOrder(orderId, player.getUUID())) {
            source.sendFailure(Component.literal(
                    "Не удалось отменить заказ: он не найден, уже закрыт или у тебя нет прав. "
                            + "Отменить заказ может его автор или владелец мира."
            ));
            return 0;
        }
        source.sendSuccess(() -> Component.literal("Заказ Create #" + orderId + " отменён."), false);
        return 1;
    }

    private static int listCreateMaterialOrders(CommandSourceStack source) {
        var orders = BoryaWorldData.get(source.getServer()).getCreateMaterialOrders();
        if (orders.isEmpty()) {
            source.sendSuccess(() -> Component.literal("Очередь материалов Create пуста."), false);
            return 0;
        }
        source.sendSuccess(() -> Component.literal("Заказы материалов Create:"), false);
        for (var order : orders) {
            String itemName = BuiltInRegistries.ITEM.getOptional(ResourceLocation.tryParse(order.itemId()))
                    .map(item -> item.getDescription().getString()).orElse(order.itemId());
            String notice = order.lastNotice().isBlank() ? "" : " • причина ожидания: " + order.lastNotice();
            source.sendSuccess(() -> Component.literal("#" + order.id() + " • "
                    + order.amount() + " × " + itemName + " • " + order.statusLabel()
                    + " • заказчик: " + order.requesterName() + notice), false);
        }
        return orders.size();
    }

    private static int listCreateMachineJobs(CommandSourceStack source) {
        ServerPlayer player = source.getPlayer();
        if (player == null) return 0;
        BoryaWorldData data = BoryaWorldData.get(source.getServer());
        int listed = 0;
        for (BoryaWorldData.CreatePressJob job : data.getCreatePressJobs()) {
            if (!job.isOpen() || !job.requesterId().equals(player.getUUID())) continue;
            source.sendSuccess(() -> Component.literal(
                    "Create #" + job.id() + " | пресс | " + job.status()
                            + " | результат " + job.collectedOutputCount() + "/" + job.expectedOutputCount()
                            + " | " + job.pressX() + " " + job.pressY() + " " + job.pressZ()), false);
            listed++;
        }
        for (BoryaWorldData.CreateMillstoneJob job : data.getCreateMillstoneJobs()) {
            if (!job.isOpen() || !job.requesterId().equals(player.getUUID())) continue;
            source.sendSuccess(() -> Component.literal(
                    "Create #" + job.id() + " | мельница | " + job.status()
                            + " | результат " + job.collectedOutputCount() + "/" + job.expectedOutputCount()
                            + " | " + job.x() + " " + job.y() + " " + job.z()), false);
            listed++;
        }
        for (BoryaWorldData.CreateMixerJob job : data.getCreateMixerJobs()) {
            if (!job.isOpen() || !job.requesterId().equals(player.getUUID())) continue;
            source.sendSuccess(() -> Component.literal(
                    "Create #" + job.id() + " | миксер/компактирующий пресс | " + job.status()
                            + " | результат " + job.collectedOutputCount() + "/" + job.expectedOutputCount()
                            + " | " + job.x() + " " + job.y() + " " + job.z()), false);
            listed++;
        }
        for (BoryaWorldData.CreateSawJob job : data.getCreateSawJobs()) {
            if (!job.isOpen() || !job.requesterId().equals(player.getUUID())) continue;
            source.sendSuccess(() -> Component.literal(
                    "Create #" + job.id() + " | механическая пила | " + job.status()
                            + " | результат " + job.collectedOutputs().values().stream().mapToInt(Integer::intValue).sum()
                            + "/" + job.expectedOutputs().values().stream().mapToInt(Integer::intValue).sum()
                            + " | " + job.x() + " " + job.y() + " " + job.z()), false);
            listed++;
        }
        for (BoryaWorldData.CreateDeployerJob job : data.getCreateDeployerJobs()) {
            if (!job.isOpen() || !job.requesterId().equals(player.getUUID())) continue;
            source.sendSuccess(() -> Component.literal(
                    "Create #" + job.id() + " | деплойер | " + job.status()
                            + " | результат " + job.collectedOutputs().values().stream().mapToInt(Integer::intValue).sum()
                            + "/" + job.expectedOutputs().values().stream().mapToInt(Integer::intValue).sum()
                            + " | " + job.x() + " " + job.y() + " " + job.z()), false);
            listed++;
        }
        if (listed == 0) {
            source.sendSuccess(() -> Component.literal("У тебя нет активных заданий Create."), false);
        }
        return listed;
    }

    private static int listCreateProductionPlans(CommandSourceStack source) {
        ServerPlayer player = source.getPlayer();
        if (player == null) return 0;
        BoryaWorldData data = BoryaWorldData.get(source.getServer());
        var plans = data.getCreateProductionPlans().stream()
                .filter(plan -> plan.requesterId().equals(player.getUUID()) || data.isOwner(player.getUUID()))
                .toList();
        if (plans.isEmpty()) {
            source.sendSuccess(() -> Component.literal("У тебя нет сохранённых производственных планов Create."), false);
            return 0;
        }
        source.sendSuccess(() -> Component.literal("Производственные планы Create:"), false);
        for (var plan : plans) {
            String outputName = BuiltInRegistries.ITEM.getOptional(ResourceLocation.tryParse(plan.outputItemId()))
                    .map(item -> item.getDescription().getString()).orElse(plan.outputItemId());
            String inputName = BuiltInRegistries.ITEM.getOptional(ResourceLocation.tryParse(plan.inputItemId()))
                    .map(item -> item.getDescription().getString()).orElse(plan.inputItemId());
            String notice = plan.lastNotice().isBlank() ? "" : " • " + plan.lastNotice();
            String stationName = switch (plan.stationType()) {
                case "MILLSTONE" -> "мельница";
                case "MIXER" -> "миксер";
                default -> "пресс";
            };
            source.sendSuccess(() -> Component.literal("#" + plan.id() + " • " + plan.status()
                    + " • станок: " + stationName + " • " + plan.batches() + " циклов • "
                    + plan.inputAmount() + " × " + inputName + " → " + outputName
                    + " • " + plan.requesterName() + notice), false);
        }
        return plans.size();
    }

    private static int cancelCreateProductionPlan(CommandSourceStack source, long planId) {
        ServerPlayer player = source.getPlayer();
        if (player == null) return 0;
        BoryaWorldData data = BoryaWorldData.get(source.getServer());
        if (!data.cancelCreateProductionPlan(planId, player.getUUID())) {
            source.sendFailure(Component.literal(
                    "План не найден, уже запущен или закрыт, либо у тебя нет прав. Активный цикл пресса отменять автоматически нельзя."
            ));
            return 0;
        }
        source.sendSuccess(() -> Component.literal("Ожидающий план Create #" + planId + " отменён."), false);
        return 1;
    }

    private static int showIntegrations(CommandSourceStack source) {
        MinecraftServer server = source.getServer();
        var definitions = IntegrationManager.definitions();
        source.sendSuccess(() -> Component.literal("Дополнительные системы Бори:"), false);

        for (IntegrationManager.IntegrationDefinition definition : definitions) {
            boolean installed = IntegrationManager.isInstalled(definition.id());
            boolean seen = IntegrationManager.isBranchVisible(server, definition.id());
            var progress = IntegrationManager.getProgress(server, definition.id());

            String state;
            if (installed && seen) {
                state = "активна";
            } else if (installed) {
                state = "обнаружена, будет добавлена после обновления состояния мира";
            } else if (seen) {
                state = "мод не установлен, сохранённый прогресс оставлен";
            } else {
                state = "не обнаружена";
            }

            String line = definition.displayName() + ": " + state
                    + "; уровень навыка — " + progress.level()
                    + "; опыт — " + progress.experience();
            source.sendSuccess(() -> Component.literal(line), false);
        }
        source.sendSuccess(() -> Component.literal(
                "Установка или удаление дополнительного мода не удаляет сохранённый прогресс."
        ), false);
        return definitions.size();
    }

    private static int boardBoryaTrain(CommandSourceStack source) {
        ServerPlayer player = source.getPlayer();
        if (player == null) return 0;
        var result = dev.boryaplus.compat.RailwayTransportAdapter.board(player);
        if (result.success()) {
            source.sendSuccess(() -> Component.literal(
                    "Боря занял пассажирское место в транспорте."
            ), false);
            return 1;
        }
        source.sendFailure(Component.literal(result.message()));
        return 0;
    }

    private static int leaveBoryaTrain(CommandSourceStack source) {
        ServerPlayer player = source.getPlayer();
        if (player == null) return 0;
        var result = dev.boryaplus.compat.RailwayTransportAdapter.leave(player);
        if (result.success()) {
            source.sendSuccess(() -> Component.literal(result.message()), false);
            return 1;
        }
        source.sendFailure(Component.literal(result.message()));
        return 0;
    }

    private static int showBoryaTrainStatus(CommandSourceStack source) {
        ServerPlayer player = source.getPlayer();
        if (player == null) return 0;
        source.sendSuccess(() -> Component.literal(
                dev.boryaplus.compat.RailwayTransportAdapter.status(player)
        ), false);
        return 1;
    }

    private static int boardBoryaAircraft(CommandSourceStack source) {
        ServerPlayer player = source.getPlayer();
        if (player == null) return 0;
        var result = dev.boryaplus.compat.AeronauticsTransportAdapter.board(player);
        if (result.success()) {
            source.sendSuccess(() -> Component.literal(result.message()), false);
            return 1;
        }
        source.sendFailure(Component.literal(result.message()));
        return 0;
    }

    private static int leaveBoryaAircraft(CommandSourceStack source) {
        ServerPlayer player = source.getPlayer();
        if (player == null) return 0;
        var result = dev.boryaplus.compat.AeronauticsTransportAdapter.leave(player);
        if (result.success()) {
            source.sendSuccess(() -> Component.literal(result.message()), false);
            return 1;
        }
        source.sendFailure(Component.literal(result.message()));
        return 0;
    }

    private static int showBoryaAircraftStatus(CommandSourceStack source) {
        ServerPlayer player = source.getPlayer();
        if (player == null) return 0;
        source.sendSuccess(() -> Component.literal(
                dev.boryaplus.compat.AeronauticsTransportAdapter.status(player)
        ), false);
        return 1;
    }

    private static int showSettings(CommandSourceStack source) {
        ServerPlayer player = source.getPlayer();
        if (player == null) {
            source.sendFailure(Component.literal("Эти настройки доступны только игроку."));
            return 0;
        }

        BoryaWorldData.PlayerMemory memory = BoryaWorldData.get(source.getServer())
                .getPlayerMemory(player.getUUID());
        source.sendSuccess(() -> Component.literal(
                "Настройки общения с Борей: стиль — " + modeLabel(memory.getCommunicationMode())
                        + "; шутки — " + onOff(memory.areJokesEnabled())
                        + "; самостоятельные предложения — " + onOff(memory.areAutonomousSuggestionsEnabled())
                        + "."
        ), false);
        source.sendSuccess(() -> Component.literal(
                "Команды: /borya mode <reserved|lively|talkative>, /borya jokes <true|false>, "
                        + "/borya suggestions <true|false>."
        ), false);
        return 1;
    }

    private static int setMode(CommandSourceStack source, String rawMode) {
        ServerPlayer player = source.getPlayer();
        if (player == null) {
            return 0;
        }

        String mode = rawMode.toLowerCase(Locale.ROOT);
        if (!mode.equals("reserved") && !mode.equals("lively") && !mode.equals("talkative")) {
            source.sendFailure(Component.literal(
                    "Неизвестный режим. Выбери reserved, lively или talkative."
            ));
            return 0;
        }

        BoryaWorldData.get(source.getServer())
                .getPlayerMemory(player.getUUID())
                .setCommunicationMode(mode.toUpperCase(Locale.ROOT));
        source.sendSuccess(() -> Component.literal(
                "Стиль общения Бори изменён: " + modeLabel(mode.toUpperCase(Locale.ROOT)) + "."
        ), false);
        return 1;
    }

    private static int setJokes(CommandSourceStack source, boolean enabled) {
        ServerPlayer player = source.getPlayer();
        if (player == null) {
            return 0;
        }
        BoryaWorldData.get(source.getServer())
                .getPlayerMemory(player.getUUID())
                .setJokesEnabled(enabled);
        source.sendSuccess(() -> Component.literal(
                "Шутки Бори: " + onOff(enabled) + "."
        ), false);
        return 1;
    }

    private static int setSuggestions(CommandSourceStack source, boolean enabled) {
        ServerPlayer player = source.getPlayer();
        if (player == null) {
            return 0;
        }
        BoryaWorldData.get(source.getServer())
                .getPlayerMemory(player.getUUID())
                .setAutonomousSuggestionsEnabled(enabled);
        source.sendSuccess(() -> Component.literal(
                "Самостоятельные предложения Бори: " + onOff(enabled) + "."
        ), false);
        return 1;
    }

    private static int listHelpers(CommandSourceStack source) {
        ServerPlayer viewer = source.getPlayer();
        if (viewer == null) return 0;
        BoryaWorldData data = BoryaWorldData.get(source.getServer());
        if (!data.isOwner(viewer.getUUID())) {
            source.sendFailure(Component.literal("Список помощников может просматривать только главный игрок."));
            return 0;
        }

        var helpers = data.getHelperOrderPermissions().entrySet().stream()
                .filter(entry -> Boolean.TRUE.equals(entry.getValue()))
                .map(entry -> {
                    UUID id = entry.getKey();
                    ServerPlayer online = source.getServer().getPlayerList().getPlayer(id);
                    String name = online != null
                            ? online.getGameProfile().getName()
                            : data.getPlayerMemory(id).getLastKnownName();
                    if (name == null || name.isBlank()) name = id.toString();
                    return new java.util.AbstractMap.SimpleImmutableEntry<>(name, online != null);
                })
                .sorted(java.util.Map.Entry.comparingByKey(String.CASE_INSENSITIVE_ORDER))
                .toList();

        if (helpers.isEmpty()) {
            source.sendSuccess(() -> Component.literal("Помощников с разрешением на поручения пока нет."), false);
            return 0;
        }
        source.sendSuccess(() -> Component.literal("Помощники с разрешением на создание поручений:"), false);
        for (var helper : helpers) {
            String status = helper.getValue() ? "в сети" : "не в сети";
            source.sendSuccess(() -> Component.literal("• " + helper.getKey() + " (" + status + ")"), false);
        }
        return helpers.size();
    }

    private static int setHelperOrdersPermission(
            CommandSourceStack source, ServerPlayer target, boolean allowed) {
        ServerPlayer owner = source.getPlayer();
        if (owner == null || !BoryaWorldData.get(source.getServer()).isOwner(owner.getUUID())) {
            source.sendFailure(Component.literal("Только главный игрок может менять права помощников."));
            return 0;
        }
        if (owner.getUUID().equals(target.getUUID())) {
            source.sendFailure(Component.literal("У главного игрока уже есть все права."));
            return 0;
        }

        BoryaWorldData data = BoryaWorldData.get(source.getServer());
        data.registerPlayer(target.getUUID(), target.getGameProfile().getName());
        data.setHelperOrderPermission(target.getUUID(), allowed);
        String targetName = target.getGameProfile().getName();
        source.sendSuccess(() -> Component.literal(
                "Помощник " + targetName + ": создание поручений " + (allowed ? "разрешено" : "запрещено") + "."
        ), false);
        target.sendSystemMessage(Component.literal(
                "Главный игрок " + (allowed ? "разрешил" : "запретил") + " тебе создавать поручения Боре."
        ));
        return 1;
    }

    private static int addOrder(CommandSourceStack source, String description) {
        ServerPlayer player = source.getPlayer();
        if (player == null) {
            return 0;
        }
        BoryaWorldData data = BoryaWorldData.get(source.getServer());
        if (!data.canSubmitOrders(player.getUUID())) {
            source.sendFailure(Component.literal(
                    "Главный игрок ещё не разрешил тебе создавать поручения. Попроси его включить /borya helper <игрок> orders true."
            ));
            return 0;
        }
        data.registerPlayer(player.getUUID(), player.getGameProfile().getName());
        BoryaWorldData.OrderRecord order = data.addOrder(
                player.getUUID(),
                player.getGameProfile().getName(),
                description,
                source.getLevel().getGameTime()
        );
        if (order == null) {
            source.sendFailure(Component.literal(
                    "Не удалось добавить поручение. Проверь длину текста (1–120 символов) и число активных поручений (максимум 32)."
            ));
            return 0;
        }
        source.sendSuccess(() -> Component.literal(
                "Поручение #" + order.id() + " добавлено в общую очередь. Пока оно записано и ожидает подключения исполнителя."
        ), false);
        return 1;
    }

    private static int dispatchWoodOrder(CommandSourceStack source, long orderId) {
        ServerPlayer player = source.getPlayer();
        if (player == null) return 0;

        BoryaWorldData data = BoryaWorldData.get(source.getServer());
        BoryaWorldData.OrderRecord order = data.findOrder(orderId);
        if (order == null || !data.canManageOrder(orderId, player.getUUID())) {
            source.sendFailure(Component.literal("Поручение не найдено или у тебя нет прав на его передачу Боре."));
            return 0;
        }
        if (data.hasActiveOrderExecution()) {
            source.sendFailure(Component.literal("Боря уже выполняет другое поручение. Сначала заверши или останови его."));
            return 0;
        }

        String description = order.description().toLowerCase(Locale.ROOT);
        if (!(description.contains("дерев") || description.contains("бревн")
                || description.contains("древес") || description.contains("wood")
                || description.contains("log"))) {
            source.sendFailure(Component.literal(
                    "Этот исполнитель обрабатывает только поручения, связанные с деревом или брёвнами. Добавь соответствующее поручение в очередь."
            ));
            return 0;
        }

        var borya = Wheel.ближний(player);
        if (borya == null) {
            source.sendFailure(Component.literal("Боря должен быть в том же измерении и не дальше 128 блоков."));
            return 0;
        }
        if (borya.дрова() != null || borya.ordered() || !borya.tasks().безДела()) {
            source.sendFailure(Component.literal("Боря сейчас занят. Я не буду прерывать его текущую работу ради нового поручения."));
            return 0;
        }

        var choice = Wheel.ответы(player, borya, null).stream()
                .filter(answer -> answer.можно())
                .filter(answer -> answer.id().equals("дерево") || answer.id().startsWith("дерево:"))
                .min(java.util.Comparator.comparingInt(answer -> {
                    if (answer.id().equals("дерево")) return Integer.MAX_VALUE;
                    try {
                        return Integer.parseInt(answer.id().substring("дерево:".length()));
                    } catch (NumberFormatException ignored) {
                        return Integer.MAX_VALUE - 1;
                    }
                }))
                .orElse(null);
        if (choice == null) {
            source.sendFailure(Component.literal("Оригинальная система Бори сейчас не разрешает добычу дерева. Проверь погоду, состояние Бори и доступные навыки."));
            return 0;
        }

        boolean accepted = Wheel.выбрал(player, new WheelPick(choice.id(), Long.MIN_VALUE));
        if (!accepted || borya.дрова() == null || !player.getUUID().equals(borya.дрова().чей)) {
            source.sendFailure(Component.literal("Боря не принял задание. Поручение осталось в очереди."));
            return 0;
        }

        boolean recorded = data.startWoodExecution(
                orderId,
                player.getUUID(),
                player.getUUID(),
                source.getServer().overworld().getGameTime()
        );
        if (!recorded) {
            // The original request was accepted in the same server tick. The queue
            // should not normally fail now, but do not claim that it was recorded.
            borya.дрова().бросил = "хватит";
            source.sendFailure(Component.literal("Боря начал останавливаться, но очередь не смогла закрепить поручение. Проверь состояние задания."));
            return 0;
        }

        source.sendSuccess(() -> Component.literal(
                "Поручение #" + orderId + " передано Боре: добыть дерево. Прогресс будет считаться по реально срубленным брёвнам."
        ), false);
        return 1;
    }

    private static int dispatchFoodOrder(CommandSourceStack source, long orderId) {
        ServerPlayer player = source.getPlayer();
        if (player == null) return 0;

        BoryaWorldData data = BoryaWorldData.get(source.getServer());
        BoryaWorldData.OrderRecord order = data.findOrder(orderId);
        if (order == null || !data.canManageOrder(orderId, player.getUUID())) {
            source.sendFailure(Component.literal("Поручение не найдено или у тебя нет прав на его передачу Боре."));
            return 0;
        }
        if (data.hasActiveOrderExecution()) {
            source.sendFailure(Component.literal("Боря уже выполняет другое поручение. Сначала заверши или останови его."));
            return 0;
        }

        String description = order.description().toLowerCase(Locale.ROOT);
        if (!(description.contains("ед") || description.contains("пищ") || description.contains("food"))) {
            source.sendFailure(Component.literal(
                    "Этот исполнитель обрабатывает поручения о поиске еды. Создай поручение с описанием «Найди еды»."
            ));
            return 0;
        }

        var borya = Wheel.ближний(player);
        if (borya == null) {
            source.sendFailure(Component.literal("Боря должен быть в том же измерении и не дальше 128 блоков."));
            return 0;
        }
        if (borya.дрова() != null || borya.найдиЕды() != null || borya.ordered() || !borya.tasks().безДела()) {
            source.sendFailure(Component.literal("Боря сейчас занят. Я не буду прерывать его текущую работу ради нового поручения."));
            return 0;
        }

        var choice = Wheel.ответы(player, borya, null).stream()
                .filter(answer -> answer.можно() && answer.id().equals("еды"))
                .findFirst()
                .orElse(null);
        if (choice == null) {
            source.sendFailure(Component.literal("Оригинальная система Бори сейчас не разрешает поиск еды. Проверь погоду, усталость и состояние Бори."));
            return 0;
        }

        boolean accepted = Wheel.выбрал(player, new WheelPick(choice.id(), Long.MIN_VALUE));
        if (!accepted || !player.getUUID().equals(borya.найдиЕды())) {
            source.sendFailure(Component.literal("Боря не принял поиск еды. Поручение осталось в очереди."));
            return 0;
        }

        boolean recorded = data.startFoodExecution(
                orderId,
                player.getUUID(),
                player.getUUID(),
                ResourceMonitor.countFood(player.getInventory()),
                source.getServer().overworld().getGameTime()
        );
        if (!recorded) {
            borya.найдиЕдыПозвать();
            source.sendFailure(Component.literal("Боря начал возвращаться, но очередь не смогла закрепить поручение."));
            return 0;
        }

        source.sendSuccess(() -> Component.literal(
                "Поручение #" + orderId + " передано Боре: найти еду и принести её тебе. Завершение подтвердится по изменению твоего инвентаря."
        ), false);
        return 1;
    }

    private static boolean stopFoodExecution(ServerPlayer player, BoryaWorldData.OrderRecord order) {
        if (order == null || !"FOOD".equals(order.executionAction())
                || !"IN_PROGRESS".equals(order.status())) {
            return true;
        }

        BoryaEntity borya = ResourceMonitor.findBorya(player.server);
        if (borya == null) {
            return false;
        }
        if (order.assigneeId() == null || !order.assigneeId().equals(borya.найдиЕды())) {
            return true;
        }

        // This is the same return signal used by the original Wheel "Иди за мной" branch.
        borya.найдиЕдыПозвать();
        return true;
    }

    private static boolean stopWoodExecution(ServerPlayer player, BoryaWorldData.OrderRecord order) {
        if (order == null || !"WOOD".equals(order.executionAction())
                || !"IN_PROGRESS".equals(order.status())) {
            return true;
        }

        var borya = ResourceMonitor.findBorya(player.server);
        if (borya == null) {
            return false;
        }
        var request = borya.дрова();
        if (request == null || order.assigneeId() == null
                || !order.assigneeId().equals(request.чей)) {
            return true;
        }
        if (!request.идёт()) {
            // The original AI has moved into its final hand-off stage. Do not
            // claim that it was stopped when that stage cannot be interrupted.
            return false;
        }

        // This is the same stop signal used by the original Wheel option
        // "дрова_хватит". It also works when the owner is in another vanilla dimension.
        request.бросил = "хватит";
        return true;
    }

    private static int listOrders(CommandSourceStack source) {
        BoryaWorldData data = BoryaWorldData.get(source.getServer());
        var orders = data.getOrders().stream()
                .sorted(java.util.Comparator.comparingLong(BoryaWorldData.OrderRecord::id).reversed())
                .limit(10)
                .toList();
        int activeCount = data.getOpenOrders().size();
        if (orders.isEmpty()) {
            source.sendSuccess(() -> Component.literal("Очередь поручений пуста."), false);
            return 0;
        }
        source.sendSuccess(() -> Component.literal(
                "Поручения: активных — " + activeCount + "; последние записи — " + orders.size() + "."
        ), false);
        for (BoryaWorldData.OrderRecord order : orders) {
            String execution = switch (order.executionAction()) {
                case "WOOD" -> " • добыча дерева";
                case "FOOD" -> " • поиск еды";
                default -> "";
            };
            String line = "#" + order.id() + " • " + order.statusLabel()
                    + " • " + order.progress() + "%" + execution + " • " + order.description()
                    + " — " + order.requesterName();
            source.sendSuccess(() -> Component.literal(line), false);
        }
        return orders.size();
    }

    private static int cancelOrder(CommandSourceStack source, long orderId) {
        ServerPlayer player = source.getPlayer();
        if (player == null) {
            return 0;
        }
        BoryaWorldData data = BoryaWorldData.get(source.getServer());
        BoryaWorldData.OrderRecord order = data.findOrder(orderId);
        if (order != null && !stopWoodExecution(player, order)) {
            source.sendFailure(Component.literal("Не получилось остановить добычу дерева через оригинальное меню Бори. Поручение не отменено."));
            return 0;
        }
        if (order != null && !stopFoodExecution(player, order)) {
            source.sendFailure(Component.literal("Не удалось попросить Борю вернуться с едой. Поручение не отменено."));
            return 0;
        }
        if (!data.cancelOrder(orderId, player.getUUID())) {
            source.sendFailure(Component.literal(
                    "Поручение не найдено, уже закрыто или у тебя нет прав его отменить. Главный игрок может отменять любые поручения."
            ));
            return 0;
        }
        source.sendSuccess(() -> Component.literal("Поручение #" + orderId + " отменено."), false);
        return 1;
    }

    private static int updateOrder(CommandSourceStack source, long orderId, String status, int progress) {
        ServerPlayer player = source.getPlayer();
        if (player == null) return 0;
        BoryaWorldData data = BoryaWorldData.get(source.getServer());
        BoryaWorldData.OrderRecord order = data.findOrder(orderId);
        if (status.equals("PAUSED") && order != null && !stopWoodExecution(player, order)) {
            source.sendFailure(Component.literal("Не получилось остановить добычу дерева через оригинальное меню Бори. Поручение не приостановлено."));
            return 0;
        }
        if (status.equals("PAUSED") && order != null && !stopFoodExecution(player, order)) {
            source.sendFailure(Component.literal("Не удалось попросить Борю вернуться с едой. Поручение не приостановлено."));
            return 0;
        }
        boolean updated = data.updateOrder(orderId, player.getUUID(), status, progress);
        if (!updated) {
            source.sendFailure(Component.literal(
                    "Не удалось изменить поручение. Оно может быть закрыто или у тебя нет прав."
            ));
            return 0;
        }
        String label = switch (status) {
            case "IN_PROGRESS" -> "в работе";
            case "PAUSED" -> "приостановлено";
            case "COMPLETED" -> "выполнено";
            case "NEEDS_ATTENTION" -> "требует внимания";
            default -> "обновлено";
        };
        source.sendSuccess(() -> Component.literal(
                "Поручение #" + orderId + ": " + label
                        + (status.equals("PAUSED") ? "" : " (" + (status.equals("COMPLETED") ? 100 : Math.max(0, progress)) + "%).")
        ), false);
        return 1;
    }

    private static int showSupplies(CommandSourceStack source) {
        var counts = ResourceMonitor.getCurrentSupplyCounts(source.getServer(), source.getPlayer());
        if (counts == null) {
            source.sendFailure(Component.literal("Не удалось проверить запасы: Боря сейчас не найден в загруженных измерениях."));
            return 0;
        }

        BoryaWorldData data = BoryaWorldData.get(source.getServer());
        source.sendSuccess(() -> Component.literal("Доступные запасы Бори (сумка + сундуки дома):"), false);
        for (ResourceMonitor.Category category : ResourceMonitor.CATEGORIES) {
            int amount = counts.getOrDefault(category.id(), 0);
            int threshold = data.getResourceThreshold(category.id());
            String state = amount < threshold ? "мало" : "норма";
            source.sendSuccess(() -> Component.literal(
                    category.label() + ": " + amount + " / " + threshold + " — " + state
            ), false);
        }
        source.sendSuccess(() -> Component.literal(
                "Учитываются сумка Бори, вложенные рюкзаки Sophisticated Backpacks и сундуки его дома в загруженных чанках."
        ), false);
        return 1;
    }

    private static int setRestockDecision(CommandSourceStack source, String categoryId, boolean declined) {
        ServerPlayer player = source.getPlayer();
        if (player == null) return 0;
        BoryaWorldData data = BoryaWorldData.get(source.getServer());
        if (!data.isOwner(player.getUUID())) {
            source.sendFailure(Component.literal("Решение о пополнении запасов может менять только главный игрок."));
            return 0;
        }
        if (!ResourceMonitor.isKnownCategory(categoryId)) {
            source.sendFailure(Component.literal("Неизвестная категория запасов."));
            return 0;
        }
        data.setRestockDeclined(categoryId, declined);
        if (declined) {
            data.setLowResourceAlert(categoryId, true);
        } else {
            data.setLowResourceAlert(categoryId, false);
        }
        String label = ResourceMonitor.categoryLabel(categoryId);
        source.sendSuccess(() -> Component.literal(
                declined
                        ? "Боря не будет просить пополнить категорию «" + label + "», пока запас не восстановится до нормы."
                        : "Запросы на пополнение категории «" + label + "» снова разрешены."
        ), false);
        return 1;
    }

    private static int setResourceThreshold(CommandSourceStack source, String categoryId, int amount) {
        ServerPlayer player = source.getPlayer();
        if (player == null) return 0;
        BoryaWorldData data = BoryaWorldData.get(source.getServer());
        if (!data.isOwner(player.getUUID())) {
            source.sendFailure(Component.literal("Пороговые запасы может менять только главный игрок."));
            return 0;
        }
        if (!data.setResourceThreshold(categoryId, amount)) {
            source.sendFailure(Component.literal("Неизвестная категория запасов."));
            return 0;
        }
        int effectiveThreshold = data.getResourceThreshold(categoryId);
        source.sendSuccess(() -> Component.literal(
                "Минимальный нормальный запас «" + ResourceMonitor.categoryLabel(categoryId)
                        + "» установлен: " + effectiveThreshold + ". (Нижняя граница — 15.)"
        ), false);
        return 1;
    }

    private static String modeLabel(String mode) {
        return switch (mode) {
            case "RESERVED" -> "Сдержанный";
            case "TALKATIVE" -> "Общительный";
            default -> "Живой";
        };
    }

    private static String onOff(boolean enabled) {
        return enabled ? "включены" : "выключены";
    }
}

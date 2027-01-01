package net.omori_sunny.create_waterparked.gametest;

import com.mojang.authlib.GameProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.CustomModelData;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.omori_sunny.create_waterparked.content.park.WaterBlasterItem;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.UUID;

@GameTestHolder("create_waterparked")
@PrefixGameTestTemplate(false)
public class ParkGearGameTests {
    private static final InteractionHand HAND = InteractionHand.MAIN_HAND;
    private static final BlockPos POOL = new BlockPos(1, 1, 2);

    private static Item equip(Player player, String id) {
        var item = BuiltInRegistries.ITEM.getOptional(ResourceLocation.fromNamespaceAndPath("create_waterparked", id)).orElseThrow();
        player.setItemInHand(HAND, new ItemStack(item));
        return item;
    }

    private static void fill(GameTestHelper test) {
        for (int x = 0; x <= 2; x++) {
            var p = POOL.east(x);
            test.setBlock(p.below(), Blocks.STONE);
            test.setBlock(p, Blocks.WATER);
            test.setBlock(p.above(), Blocks.WATER);
        }
    }

    @GameTest(template = "pool_test")
    public static void waterBlasterUsesOneSource(GameTestHelper test) {
        fill(test);
        var level = test.getLevel();
        var player = test.makeMockPlayer(GameType.SURVIVAL);
        var blaster = equip(player, "brass_water_blaster");
        var held = player.getItemInHand(HAND);
        var source = test.absolutePos(POOL.above());
        player.setPos(Vec3.atBottomCenterOf(source.above()));
        player.setXRot(90);
        player.setShiftKeyDown(true);
        player.getAbilities().mayBuild = false;
        test.assertTrue(blaster.use(level, player, HAND).getResult() == InteractionResult.FAIL &&
                level.getBlockState(source).is(Blocks.WATER), "Read-only player removed a source");
        player.getAbilities().mayBuild = true;
        test.assertTrue(blaster.use(level, player, HAND).getResult().consumesAction() &&
                level.isEmptyBlock(source) && WaterBlasterItem.Companion.water(held) == WaterBlasterItem.CAPACITY,
                "Blaster failed to collect a water source");
        player.setShiftKeyDown(false);
        blaster.use(level, player, HAND);
        blaster.releaseUsing(held, level, player, blaster.getUseDuration(held, player) - 20);
        player.stopUsingItem();
        int remaining = WaterBlasterItem.CAPACITY - WaterBlasterItem.SHOT;
        test.assertTrue(WaterBlasterItem.Companion.water(held) == remaining &&
                player.getCooldowns().isOnCooldown(blaster), "Blaster did not charge one shot");
        player.getCooldowns().removeCooldown(blaster);
        player.setShiftKeyDown(true);
        test.assertTrue(blaster.use(level, player, HAND).getResult() == InteractionResult.FAIL &&
                level.getBlockState(source.below()).is(Blocks.WATER) && WaterBlasterItem.Companion.water(held) == remaining,
                "A partial refill wasted a source");
        test.succeed();
    }

    private static class GaugeReader extends Player {
        private Component reading;

        GaugeReader(GameTestHelper test) {
            super(test.getLevel(), test.absolutePos(POOL.above(2)), 0, new GameProfile(UUID.randomUUID(), "gauge-reader"));
        }

        @Override public boolean isCreative() { return false; }
        @Override public boolean isSpectator() { return false; }
        @Override public void displayClientMessage(Component message, boolean actionBar) {
            if (actionBar) reading = message;
        }

        void measure(GameTestHelper test, Item gauge, String expected, Object... args) {
            reading = null;
            getCooldowns().removeCooldown(gauge);
            gauge.use(test.getLevel(), this, HAND);
            test.assertTrue(expected == null ? reading == null :
                    reading != null && reading.getContents() instanceof TranslatableContents text &&
                    text.getKey().equals(gauge.getDescriptionId() + "." + expected) && Arrays.equals(text.getArgs(), args),
                    "Unexpected gauge reading " + reading);
            test.assertTrue(getItemInHand(HAND).is(gauge) && getCooldowns().isOnCooldown(gauge), "Gauge use failed");
        }
    }

    private static void assertSavedReading(GameTestHelper test, ItemStack stack, int expected) {
        var registries = test.getLevel().registryAccess();
        var restored = ItemStack.parse(registries, stack.save(registries)).orElseThrow();
        var tooltip = new ArrayList<Component>();
        restored.getItem().appendHoverText(restored, Item.TooltipContext.of(test.getLevel()), tooltip, TooltipFlag.NORMAL);
        if (expected == 0) {
            test.assertTrue(!restored.has(DataComponents.CUSTOM_MODEL_DATA) && tooltip.isEmpty(), "Unused gauge has a reading");
            return;
        }
        test.assertTrue(restored.getOrDefault(DataComponents.CUSTOM_MODEL_DATA, CustomModelData.DEFAULT).value() == expected,
                "Saved gauge has incorrect needle position");
        var key = restored.getDescriptionId() + (expected > 64 ? ".last_deep" : ".last");
        test.assertTrue(tooltip.size() == 1 && tooltip.getFirst().getContents() instanceof TranslatableContents text &&
                text.getKey().equals(key) && Arrays.equals(text.getArgs(), new Object[]{Math.min(64, expected)}),
                "Saved gauge has incorrect tooltip");
    }

    @GameTest(template = "pool_test")
    public static void gaugeReadsOpenWater(GameTestHelper test) {
        fill(test);
        var reader = new GaugeReader(test);
        var gauge = equip(reader, "brass_depth_gauge");
        var held = reader.getItemInHand(HAND);
        assertSavedReading(test, held, 0);
        var bottom = test.absolutePos(POOL);
        reader.setPos(Vec3.atBottomCenterOf(bottom.above(2)));
        reader.setXRot(90);
        reader.measure(test, gauge, "reading", 2, bottom.getY());
        assertSavedReading(test, held, 2);
        // A submerged reader measures above and below eye level, even while facing away.
        test.setBlock(POOL.above(2), Blocks.WATER);
        reader.setPos(Vec3.atBottomCenterOf(bottom));
        reader.setXRot(0);
        reader.baseTick();
        reader.measure(test, gauge, "reading", 3, bottom.getY());
        assertSavedReading(test, held, 3);
        reader.setPos(Vec3.atBottomCenterOf(bottom.above(2)));
        reader.setXRot(90);
        test.setBlock(POOL.above(2), Blocks.AIR);
        reader.baseTick();
        test.setBlock(POOL, Blocks.STONE);
        reader.measure(test, gauge, "reading", 1, bottom.getY() + 1);
        assertSavedReading(test, held, 1);
        test.setBlock(POOL.above(), Blocks.STONE);
        reader.measure(test, gauge, null); // Dry ground is silent and preserves the last measurement.
        assertSavedReading(test, held, 1);
        held.set(DataComponents.CUSTOM_MODEL_DATA, new CustomModelData(65));
        assertSavedReading(test, held, 65);
        assertSavedReading(test, gauge.getDefaultInstance(), 0);
        test.succeed();
    }

    @GameTest(template = "pool_test")
    public static void whistleKeepsNearestSixteen(GameTestHelper test) {
        fill(test);
        var level = test.getLevel();
        var origin = Vec3.atBottomCenterOf(test.absolutePos(POOL));
        var guard = test.makeMockPlayer(GameType.SURVIVAL);
        var whistle = equip(guard, "lifeguard_whistle");
        guard.setPos(origin.add(0, 2, 0));
        var swimmers = new ArrayList<Player>();
        try {
            // Spawn furthest first so encounter order alone cannot satisfy the distance limit.
            for (int i = 17; i > 0; i--) {
                var swimmer = test.makeMockPlayer(GameType.SURVIVAL);
                swimmers.add(swimmer);
                swimmer.setPos(origin.add(i / 8.0, 0, 0));
                test.assertTrue(level.addFreshEntity(swimmer), "Could not spawn swimmer");
                swimmer.baseTick();
                test.assertTrue(swimmer.isInWater(), "Swimmer is dry");
            }
            whistle.use(level, guard, HAND);
            test.assertTrue(whistle.use(level, guard, HAND).getResult() == InteractionResult.FAIL, "Ignored whistle cooldown");
            for (int i = 0; i < swimmers.size(); i++) {
                test.assertTrue(swimmers.get(i).hasEffect(MobEffects.DOLPHINS_GRACE) == (i > 0), "Unexpected whistle target " + i);
            }
        } finally {
            swimmers.forEach(Player::discard);
        }
        test.succeed();
    }

    @GameTest(template = "pool_test")
    public static void ringReachesLowestAir(GameTestHelper test) {
        rescue(test, false);
    }

    @GameTest(template = "pool_test")
    public static void ringRespectsWalls(GameTestHelper test) {
        rescue(test, true);
    }

    private static void rescue(GameTestHelper test, boolean wall) {
        fill(test);
        if (wall) {
            test.setBlock(POOL.east(), Blocks.STONE);
            test.setBlock(POOL.east().above(), Blocks.STONE);
        }
        var level = test.getLevel();
        var guard = test.makeMockPlayer(GameType.SURVIVAL);
        var ring = equip(guard, "rescue_ring");
        guard.setPos(Vec3.atBottomCenterOf(test.absolutePos(POOL.above(2))));
        guard.setXRot(90);
        var near = test.makeMockPlayer(GameType.SURVIVAL);
        var far = test.makeMockPlayer(GameType.SURVIVAL);
        try {
            for (Player swimmer : new Player[]{near, far}) {
                swimmer.setPos(Vec3.atBottomCenterOf(test.absolutePos(swimmer == near ? POOL : POOL.east(2))));
                test.assertTrue(level.addFreshEntity(swimmer), "Could not spawn swimmer");
                swimmer.baseTick();
                test.assertTrue(swimmer.isInWater(), "Swimmer is dry");
            }
            near.setAirSupply(260);
            far.setAirSupply(20);
            if (wall) near.addEffect(new MobEffectInstance(MobEffects.WATER_BREATHING, 600));
            var aided = wall ? near : far;
            var velocity = aided.getDeltaMovement();
            var position = aided.position();

            ring.use(level, guard, HAND);
            test.assertTrue(guard.getCooldowns().isOnCooldown(ring) && guard.getItemInHand(HAND).is(ring), "Ring was consumed or not cooled down");
            test.assertTrue(ring.use(level, guard, HAND).getResult() == InteractionResult.FAIL, "Cooldown permitted a second throw");
            var throwsInPool = level.getEntitiesOfClass(Projectile.class, test.getBounds(), p -> p.getOwner() == guard);
            test.assertTrue(throwsInPool.size() == 1, "Expected exactly one rescue ring");
            var projectile = throwsInPool.getFirst();
            // Only advance the ring, keeping the swimmers' oxygen and movement unchanged by vanilla ticks.
            for (int i = 0; i < 6 && !projectile.isRemoved(); i++) projectile.tick();
            test.assertTrue(projectile.isRemoved(), "Ring did not finish on hitting water");
            test.assertTrue(near.getAirSupply() == (wall ? near.getMaxAirSupply() : 260) &&
                    far.getAirSupply() == (wall ? 20 : 170), "Wrong swimmer or incorrect air refill");
            test.assertTrue(aided.hasEffect(MobEffects.WATER_BREATHING) &&
                    aided.getEffect(MobEffects.WATER_BREATHING).getDuration() == (wall ? 600 : 100), "Incorrect breathing duration");
            test.assertTrue(position.equals(aided.position()) && velocity.equals(aided.getDeltaMovement()), "Ring moved the swimmer");
        } finally {
            near.discard();
            far.discard();
        }
        test.succeed();
    }
}

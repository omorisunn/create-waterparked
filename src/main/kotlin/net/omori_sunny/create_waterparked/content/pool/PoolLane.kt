package net.omori_sunny.create_waterparked.content.pool

import net.minecraft.ChatFormatting
import net.minecraft.core.BlockPos
import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.player.Player
import net.minecraft.world.level.entity.EntityTypeTest
import net.minecraft.world.phys.AABB
import java.util.function.Predicate

/** Short-circuit safety checks. Only solid obstacles and missing water receive a location. */
internal object PoolLane {
    private val ANY = EntityTypeTest.forClass(Entity::class.java)
    private val PLAYER: EntityTypeTest<Entity, Player> = EntityTypeTest.forClass(Player::class.java)

    fun occupied(level: ServerLevel, area: AABB, blocks: Predicate<Entity>): Boolean {
        val first = ArrayList<Entity>(1)
        level.getEntities(ANY, area, blocks, first, 1)
        return first.isNotEmpty()
    }

    fun onTip(level: ServerLevel, pos: BlockPos): Boolean {
        val first = ArrayList<Player>(1)
        level.getEntities(PLAYER, AABB(pos), { !it.isSpectator && SpringboardFlight.standing(it, pos) }, first, 1)
        return first.isNotEmpty()
    }

    fun notice(key: String, at: BlockPos? = null): Component {
        val text = Component.translatable(key)
        if (at != null) text.append(Component.literal(" [${at.x}, ${at.y}, ${at.z}]").withStyle(ChatFormatting.GOLD))
        return text
    }
}

package net.omori_sunny.create_waterparked.client.renderer

import net.minecraft.client.renderer.entity.EntityRendererProvider
import net.omori_sunny.create_waterparked.content.raft.InflatableBoat2x2Entity

class InflatableBoat2x2Renderer(ctx: EntityRendererProvider.Context) :
    RaftRenderer<InflatableBoat2x2Entity>(ctx, "inflatable_boat_2x2")

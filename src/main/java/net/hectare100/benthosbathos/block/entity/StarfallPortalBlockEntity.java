package net.hectare100.benthosbathos.block.entity;

import net.hectare100.benthosbathos.registry.ModBlockEntities;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

public class StarfallPortalBlockEntity extends BlockEntity {
    private BlockPos portalCenter;

    public StarfallPortalBlockEntity(BlockPos pos, BlockState state) {
        super(ModBlockEntities.STARFALL_PORTAL.get(), pos, state);
        this.portalCenter = pos.above();
    }

    public void setPortalCenter(BlockPos center) {
        this.portalCenter = center.immutable();
        setChanged();
    }

    public BlockPos getPortalCenter() {
        return this.portalCenter != null ? this.portalCenter : this.worldPosition.above();
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        BlockPos c = getPortalCenter();
        tag.putInt("CenterX", c.getX());
        tag.putInt("CenterY", c.getY());
        tag.putInt("CenterZ", c.getZ());
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        if (tag.contains("CenterX")) {
            this.portalCenter = new BlockPos(tag.getInt("CenterX"), tag.getInt("CenterY"), tag.getInt("CenterZ"));
        }
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        return saveWithoutMetadata(registries);
    }

    @Nullable
    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }
}
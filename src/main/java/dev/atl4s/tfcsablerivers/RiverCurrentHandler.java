package dev.atl4s.tfcsablerivers;

import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle;
import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.companion.math.BoundingBox3dc;
import dev.ryanhcode.sable.companion.math.BoundingBox3ic;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.system.SubLevelPhysicsSystem;
import net.dries007.tfc.common.blocks.RiverWaterBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3d;

public final class RiverCurrentHandler {
    private static final double CURRENT_SPEED = 2.2;
    private static final double WATER_DRAG = 0.85;
    private static final double MAX_CURRENT_ACCELERATION = 1.8;
    private static final double DISTRIBUTED_CURRENT_DRAG = 0.45;
    private static final double MAX_DISTRIBUTED_ACCELERATION = 0.6;
    private static final double REFERENCE_VOLUME = 27.0;
    private static final double MIN_SIZE_ACCELERATION_SCALE = 0.65;
    private static final double MAX_SIZE_ACCELERATION_SCALE = 2.0;
    private static final int MAX_AXIS_SAMPLES = 5;
    private static final int DISTRIBUTED_SAMPLES = 4;
    private static final double[] Y_OFFSETS = {-0.25, 0.25, 0.75};
    private static final Vector3d WORLD_CURRENT = new Vector3d();
    private static final Vector3d WORLD_VELOCITY = new Vector3d();
    private static final Vector3d WORLD_ANGULAR_VELOCITY = new Vector3d();
    private static final Vector3d WORLD_RELATIVE_VELOCITY = new Vector3d();
    private static final Vector3d WORLD_IMPULSE = new Vector3d();
    private static final Vector3d LOCAL_IMPULSE = new Vector3d();
    private static final Vector3d LOCAL_POINT = new Vector3d();
    private static final Vector3d LOCAL_CENTER_OF_MASS = new Vector3d();
    private static final Vector3d WORLD_POINT = new Vector3d();
    private static final Vector3d WORLD_CENTER_OF_MASS = new Vector3d();
    private static final Vector3d WORLD_RADIUS = new Vector3d();
    private static final Vector3d POINT_WORLD_CURRENT = new Vector3d();
    private static final Vector3d POINT_WORLD_VELOCITY = new Vector3d();
    private static final Vector3d POINT_WORLD_RELATIVE_VELOCITY = new Vector3d();
    private static final Vector3d POINT_WORLD_IMPULSE = new Vector3d();
    private static final Vector3d POINT_LOCAL_IMPULSE = new Vector3d();

    private RiverCurrentHandler() {
    }

    public static void onPhysicsTick(SubLevelPhysicsSystem physicsSystem, double timeStep) {
        ServerLevel level = physicsSystem.getLevel();
        if (!(SubLevelContainer.getContainer(level) instanceof ServerSubLevelContainer container)) {
            return;
        }

        for (ServerSubLevel subLevel : container.getAllSubLevels()) {
            if (subLevel == null || subLevel.isRemoved()) {
                continue;
            }

            subLevel.updateBoundingBox();
            double coverage = sampleCurrent(level, subLevel.boundingBox(), WORLD_CURRENT);
            if (coverage <= 0.0 || WORLD_CURRENT.lengthSquared() <= 1.0E-8) {
                continue;
            }

            RigidBodyHandle handle = physicsSystem.getPhysicsHandle(subLevel);
            handle.getLinearVelocity(WORLD_VELOCITY);
            handle.getAngularVelocity(WORLD_ANGULAR_VELOCITY);
            WORLD_VELOCITY.y = 0.0;

            WORLD_RELATIVE_VELOCITY.set(WORLD_CURRENT)
                .mul(CURRENT_SPEED)
                .sub(WORLD_VELOCITY);

            double mass = subLevel.getMassTracker().getMass();
            double sizeAccelerationScale = sizeAccelerationScale(subLevel);
            WORLD_IMPULSE.set(WORLD_RELATIVE_VELOCITY)
                .mul(mass * WATER_DRAG * sizeAccelerationScale * coverage * timeStep);

            double maxImpulse = mass * MAX_CURRENT_ACCELERATION * sizeAccelerationScale * coverage * timeStep;
            double impulseLength = WORLD_IMPULSE.length();
            if (impulseLength > maxImpulse && impulseLength > 1.0E-10) {
                WORLD_IMPULSE.mul(maxImpulse / impulseLength);
            }

            if (WORLD_IMPULSE.lengthSquared() > 1.0E-10) {
                subLevel.logicalPose().orientation().transformInverse(WORLD_IMPULSE, LOCAL_IMPULSE);
                handle.applyLinearImpulse(LOCAL_IMPULSE);
            }

            applyDistributedCurrent(level, subLevel, handle, mass, timeStep, WORLD_RELATIVE_VELOCITY);
        }
    }

    private static double sizeAccelerationScale(ServerSubLevel subLevel) {
        BoundingBox3ic localBounds = subLevel.getPlot().getBoundingBox();
        if (localBounds == null || localBounds.volume() <= 0) {
            return 1.0;
        }

        double scale = Math.pow(REFERENCE_VOLUME / localBounds.volume(), 1.0 / 3.0);
        return clamp(scale, MIN_SIZE_ACCELERATION_SCALE, MAX_SIZE_ACCELERATION_SCALE);
    }

    private static void applyDistributedCurrent(
        ServerLevel level,
        ServerSubLevel subLevel,
        RigidBodyHandle handle,
        double mass,
        double timeStep,
        Vector3d averageRelativeVelocity
    ) {
        BoundingBox3ic localBounds = subLevel.getPlot().getBoundingBox();
        if (localBounds == null || localBounds.volume() <= 0) {
            return;
        }

        LOCAL_CENTER_OF_MASS.set(subLevel.getMassTracker().getCenterOfMass());
        WORLD_CENTER_OF_MASS.set(LOCAL_CENTER_OF_MASS);
        subLevel.logicalPose().transformPosition(WORLD_CENTER_OF_MASS);

        double minX = localBounds.minX() + 0.25;
        double maxX = localBounds.maxX() + 0.75;
        double minZ = localBounds.minZ() + 0.25;
        double maxZ = localBounds.maxZ() + 0.75;
        double y = localBounds.minY() + 0.25;

        sampleDistributedPoint(level, subLevel, handle, mass, timeStep, averageRelativeVelocity, minX, y, minZ);
        sampleDistributedPoint(level, subLevel, handle, mass, timeStep, averageRelativeVelocity, minX, y, maxZ);
        sampleDistributedPoint(level, subLevel, handle, mass, timeStep, averageRelativeVelocity, maxX, y, minZ);
        sampleDistributedPoint(level, subLevel, handle, mass, timeStep, averageRelativeVelocity, maxX, y, maxZ);
    }

    private static void sampleDistributedPoint(
        ServerLevel level,
        ServerSubLevel subLevel,
        RigidBodyHandle handle,
        double mass,
        double timeStep,
        Vector3d averageRelativeVelocity,
        double localX,
        double localY,
        double localZ
    ) {
        LOCAL_POINT.set(localX, localY, localZ);
        WORLD_POINT.set(LOCAL_POINT);
        subLevel.logicalPose().transformPosition(WORLD_POINT);

        if (!sampleColumnCurrent(level, WORLD_POINT.x, WORLD_POINT.y, WORLD_POINT.z, POINT_WORLD_CURRENT)) {
            return;
        }

        WORLD_RADIUS.set(WORLD_POINT).sub(WORLD_CENTER_OF_MASS);
        WORLD_ANGULAR_VELOCITY.cross(WORLD_RADIUS, POINT_WORLD_VELOCITY).add(WORLD_VELOCITY);
        POINT_WORLD_VELOCITY.y = 0.0;

        POINT_WORLD_RELATIVE_VELOCITY.set(POINT_WORLD_CURRENT)
            .mul(CURRENT_SPEED)
            .sub(POINT_WORLD_VELOCITY)
            .sub(averageRelativeVelocity);

        POINT_WORLD_IMPULSE.set(POINT_WORLD_RELATIVE_VELOCITY)
            .mul(mass * DISTRIBUTED_CURRENT_DRAG * timeStep / DISTRIBUTED_SAMPLES);

        double maxImpulse = mass * MAX_DISTRIBUTED_ACCELERATION * timeStep / DISTRIBUTED_SAMPLES;
        double impulseLength = POINT_WORLD_IMPULSE.length();
        if (impulseLength > maxImpulse && impulseLength > 1.0E-10) {
            POINT_WORLD_IMPULSE.mul(maxImpulse / impulseLength);
        }

        if (POINT_WORLD_IMPULSE.lengthSquared() > 1.0E-10) {
            subLevel.logicalPose().orientation().transformInverse(POINT_WORLD_IMPULSE, POINT_LOCAL_IMPULSE);
            handle.applyImpulseAtPoint(LOCAL_POINT, POINT_LOCAL_IMPULSE);
        }
    }

    private static double sampleCurrent(ServerLevel level, BoundingBox3dc bounds, Vector3d current) {
        current.zero();

        int minX = (int)Math.floor(bounds.minX());
        int maxX = (int)Math.floor(bounds.maxX());
        int minZ = (int)Math.floor(bounds.minZ());
        int maxZ = (int)Math.floor(bounds.maxZ());
        int baseY = (int)Math.floor(bounds.minY());

        int xStep = sampleStep(maxX - minX + 1);
        int zStep = sampleStep(maxZ - minZ + 1);
        int samples = 0;
        int hits = 0;

        for (int x = minX; x <= maxX; x += xStep) {
            for (int z = minZ; z <= maxZ; z += zStep) {
                for (double yOffset : Y_OFFSETS) {
                    samples++;
                    BlockPos pos = BlockPos.containing(x + 0.5, baseY + yOffset, z + 0.5);
                    if (sampleCurrentAt(level, pos, POINT_WORLD_CURRENT)) {
                        current.add(POINT_WORLD_CURRENT);
                        hits++;
                    }
                }
            }
        }

        if (hits == 0) {
            return 0.0;
        }

        current.div(hits);
        return Math.min(1.0, hits / (double)samples);
    }

    private static boolean sampleColumnCurrent(ServerLevel level, double x, double y, double z, Vector3d current) {
        current.zero();

        int hits = 0;
        for (double yOffset : Y_OFFSETS) {
            BlockPos pos = BlockPos.containing(x, y + yOffset, z);
            if (sampleCurrentAt(level, pos, POINT_WORLD_IMPULSE)) {
                current.add(POINT_WORLD_IMPULSE);
                hits++;
            }
        }

        if (hits == 0) {
            return false;
        }

        current.div(hits);
        return true;
    }

    private static boolean sampleCurrentAt(ServerLevel level, BlockPos pos, Vector3d current) {
        FluidState fluidState = level.getFluidState(pos);
        if (!fluidState.hasProperty(RiverWaterBlock.FLOW)) {
            return false;
        }

        Vec3 flow = fluidState.getFlow(level, pos);
        if (flow.lengthSqr() <= 1.0E-8) {
            return false;
        }

        current.set(flow.x, 0.0, flow.z);
        return true;
    }

    private static int sampleStep(int size) {
        return Math.max(1, (int)Math.ceil(size / (double)MAX_AXIS_SAMPLES));
    }

    private static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }
}

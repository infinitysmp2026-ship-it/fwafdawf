package com.pixy.superhero.sonic;

import com.pixy.superhero.Ability;
import com.pixy.superhero.SonicWaveConfig;
import com.pixy.superhero.SuperheroMod;
import net.fabricmc.fabric.api.networking.v1.PlayerLookup;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityPose;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.MovementType;
import net.minecraft.entity.damage.DamageSource;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.network.packet.s2c.play.EntityVelocityUpdateS2CPacket;
import net.minecraft.particle.ParticleEffect;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvent;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * /sonicwave <attacker> <victim>
 *
 * Windup (stance, energy gathering, pull-back, thrust) -> a sonic shockwave leaves the hand at the exact
 * thrust tick and travels in a straight line (no homing). It hits the victim only if the victim is inside
 * its swept path; otherwise it keeps flying and carves a crater where it really hits terrain.
 */
public final class SonicWaveAbility implements Ability {

    private final Map<UUID, Windup> windups = new HashMap<>();
    private final Map<UUID, Integer> cooldownUntil = new HashMap<>();
    private final List<Wave> waves = new ArrayList<>();

    @Override public String id() { return "sonicwave"; }

    /** Framework entry (/superhero sonicwave ...): victim = forced player or nearest player in range. */
    @Override
    public boolean tryStart(ServerWorld world, LivingEntity attacker, ServerPlayerEntity forced) {
        ServerPlayerEntity victim = forced;
        if (victim == null) {
            double best = SonicWaveConfig.get().shockwaveRange;
            best *= best;
            for (ServerPlayerEntity p : world.getPlayers()) {
                if (p == attacker || !p.isAlive() || p.isSpectator()) continue;
                double d = p.squaredDistanceTo(attacker);
                if (d < best) { best = d; victim = p; }
            }
        }
        return victim != null && start(world.getServer(), attacker, victim) == null;
    }

    /** @return null on success, otherwise a human-readable error for the command. */
    public String start(MinecraftServer server, Entity attackerE, Entity victimE) {
        SonicWaveConfig cfg = SonicWaveConfig.get();
        if (!(attackerE instanceof LivingEntity attacker)) return "Attacker must be a living entity (player, bot, NPC or mob).";
        if (!(victimE instanceof LivingEntity victim)) return "Victim must be a living entity (player, bot, NPC or mob).";
        if (attackerE == victimE) return "Attacker and victim must be different entities.";

        ServerWorld world = null;
        for (ServerWorld w : server.getWorlds()) {
            if (w.getEntity(attacker.getUuid()) == attacker) { world = w; break; }
        }
        if (world == null) return "Attacker is not loaded in any dimension.";
        if (world.getEntity(victim.getUuid()) != victim) return "Attacker and victim must be in the same dimension.";
        if (!attacker.isAlive()) return "Attacker is dead.";
        if (!victim.isAlive()) return "Victim is dead.";
        if (windups.containsKey(attacker.getUuid())) return "Attacker is already performing a Sonic Punch.";

        int now = server.getTicks();
        Integer cd = cooldownUntil.get(attacker.getUuid());
        if (cd != null && cd > now) return String.format("Attacker is on cooldown (%.1fs left).", (cd - now) / 20.0);

        double dist = attacker.distanceTo(victim);
        if (dist > cfg.shockwaveRange) {
            return String.format("Victim is out of range (%.0f blocks away, range is %.0f).", dist, cfg.shockwaveRange);
        }
        if (waves.size() >= cfg.maxActiveWaves) return "Too many active shockwaves right now, try again in a moment.";

        windups.put(attacker.getUuid(), new Windup(world, attacker, victim));
        return null;
    }

    @Override
    public void tick(MinecraftServer server) {
        if (windups.isEmpty() && waves.isEmpty() && cooldownUntil.isEmpty()) return;
        SonicWaveConfig cfg = SonicWaveConfig.get();
        int now = server.getTicks();

        Iterator<Map.Entry<UUID, Windup>> wi = windups.entrySet().iterator();
        while (wi.hasNext()) {
            Map.Entry<UUID, Windup> e = wi.next();
            Windup w = e.getValue();
            boolean done;
            try {
                done = w.tick();
            } catch (Throwable ex) {
                SuperheroMod.LOGGER.error("Sonic wave windup crashed", ex);
                w.aborted = true;
                done = true;
            }
            if (done) {
                try { w.cleanup(); } catch (Throwable ex) { SuperheroMod.LOGGER.error("cleanup failed", ex); }
                cooldownUntil.put(e.getKey(), now + (w.aborted ? 20 : cfg.cooldownTicks));
                wi.remove();
            }
        }

        Iterator<Wave> vi = waves.iterator();
        while (vi.hasNext()) {
            boolean done;
            try {
                done = vi.next().tick();
            } catch (Throwable ex) {
                SuperheroMod.LOGGER.error("Sonic wave crashed", ex);
                done = true;
            }
            if (done) vi.remove();
        }
        cooldownUntil.values().removeIf(v -> v <= now);
    }

    @Override
    public void shutdown() {
        for (Windup w : windups.values()) {
            try { w.cleanup(); } catch (Throwable ignored) {}
        }
        windups.clear();
        waves.clear();
        cooldownUntil.clear();
    }

    // ======================================================================
    // helpers
    static Vec3d pos(Entity e) { return new Vec3d(e.getX(), e.getY(), e.getZ()); }
    static Vec3d eye(Entity e) { return new Vec3d(e.getX(), e.getEyeY(), e.getZ()); }
    static Vec3d center(Entity e) { return e.getBoundingBox().getCenter(); }

    /** returns the remaining particle budget */
    static int spawn(ServerWorld w, ParticleEffect p, Vec3d at, int n, double dx, double dy, double dz, double speed, int budget) {
        if (budget <= 0) return 0;
        n = Math.min(n, budget);
        w.spawnParticles(p, at.x, at.y, at.z, n, dx, dy, dz, speed);
        return budget - n;
    }

    /** count = 0 turns the offsets into a velocity (motion streak look) */
    static int streak(ServerWorld w, ParticleEffect p, Vec3d at, Vec3d vel, double speed, int budget) {
        if (budget <= 0) return 0;
        w.spawnParticles(p, at.x, at.y, at.z, 0, vel.x, vel.y, vel.z, speed);
        return budget - 1;
    }

    static void sound(ServerWorld w, Vec3d at, SoundEvent ev, float vol, float pitch) {
        // swap for your own SoundEvent.of(Identifier.of(..)) + sounds.json for custom sounds
        w.playSound(null, at.x, at.y, at.z, ev, SoundCategory.HOSTILE, vol, pitch);
    }

    /** camera shake for nearby clients that have the mod (kind 0 = no animation-state change). */
    static void shake(ServerWorld w, int entityId, Vec3d at, float intensity) {
        SonicFxPayload payload = new SonicFxPayload(entityId, 0, at.x, at.y, at.z, intensity);
        for (ServerPlayerEntity p : PlayerLookup.around(w, at, SonicWaveConfig.get().shakeRange + 32)) {
            if (ServerPlayNetworking.canSend(p, SonicFxPayload.ID)) ServerPlayNetworking.send(p, payload);
        }
    }

    // ======================================================================
    /** The attacker's animation: stance -> gather energy -> pull back -> thrust (launch) -> follow-through. */
    private final class Windup {
        final ServerWorld world;
        final LivingEntity a, v;
        final SonicWaveConfig cfg = SonicWaveConfig.get();
        int t, life, budget;
        boolean aborted, cleaned, aiWasDisabled;

        Windup(ServerWorld world, LivingEntity a, LivingEntity v) {
            this.world = world;
            this.a = a;
            this.v = v;
            if (a instanceof MobEntity m) {
                aiWasDisabled = m.isAiDisabled();
                m.setAiDisabled(true);
            }
        }

        boolean tick() {
            life++;
            if (life > 300 || a.isRemoved() || !a.isAlive()) { aborted = true; return true; }
            budget = cfg.maxParticlesPerTick;
            t++;
            int T = cfg.animationTicks;

            if (t <= T) {
                if (v.isRemoved() || !v.isAlive()) { aborted = true; return true; }
                a.setVelocity(Vec3d.ZERO);
                a.fallDistance = 0;
                face(eye(a), center(v));

                if (t == 1) {
                    a.setPose(EntityPose.CROUCHING); // attacking stance (leans the body forward)
                    sound(world, pos(a), SoundEvents.ENTITY_WARDEN_SONIC_CHARGE, 1.2f, 1.5f);
                }
                if (t > T * 0.25) { // energy gathers around the hand and grows
                    Vec3d hand = handPos();
                    int n = 1 + (int) (4.0 * t / T);
                    budget = spawn(world, ParticleTypes.ELECTRIC_SPARK, hand, n, 0.12, 0.12, 0.12, 0.03, budget);
                    budget = spawn(world, ParticleTypes.END_ROD, hand, 1, 0.05, 0.05, 0.05, 0.01, budget);
                    if (t % 3 == 0) budget = spawn(world, ParticleTypes.SNOWFLAKE, hand, 2, 0.25, 0.25, 0.25, 0.02, budget);
                }
                if (t > T * 0.6 && t < T) { // pull the body/hand back
                    Vec3d to = center(v);
                    Vec3d h = new Vec3d(to.x - a.getX(), 0, to.z - a.getZ()).normalize();
                    a.move(MovementType.SELF, h.multiply(-0.04));
                }
                if (t == T) thrust();
            } else if (t >= T + 6) {
                return true; // follow-through finished
            } else {
                a.setVelocity(Vec3d.ZERO);
            }
            return false;
        }

        void thrust() {
            a.setPose(EntityPose.STANDING);
            a.swingHand(Hand.MAIN_HAND); // the thrust: wave leaves on exactly this tick
            Vec3d hand = handPos();
            Vec3d d = center(v).subtract(hand);
            if (d.lengthSquared() < 1e-4) d = Vec3d.fromPolar(a.getPitch(), a.getYaw());
            Vec3d dir = d.normalize();
            Vec3d start = hand.add(dir.multiply(0.8));

            waves.add(new Wave(world, a, v, start, dir));
            sound(world, start, SoundEvents.ENTITY_WARDEN_SONIC_BOOM, 2.0f, 1.3f);
            sound(world, start, SoundEvents.ITEM_MACE_SMASH_GROUND_HEAVY, 1.2f, 1.6f);
            budget = spawn(world, ParticleTypes.SONIC_BOOM, start, 1, 0, 0, 0, 0, budget);
            budget = spawn(world, ParticleTypes.CLOUD, start, 12, 0.3, 0.3, 0.3, 0.15, budget);
        }

        void cleanup() {
            if (cleaned) return;
            cleaned = true;
            a.setPose(EntityPose.STANDING);
            if (a instanceof MobEntity m) m.setAiDisabled(aiWasDisabled);
        }

        Vec3d handPos() {
            double yaw = Math.toRadians(a.getYaw());
            Vec3d right = new Vec3d(-Math.cos(yaw), 0, -Math.sin(yaw));
            Vec3d fwd = new Vec3d(-Math.sin(yaw), 0, Math.cos(yaw));
            return new Vec3d(a.getX(), a.getEyeY() - 0.35, a.getZ()).add(right.multiply(0.4)).add(fwd.multiply(0.3));
        }

        void face(Vec3d from, Vec3d to) {
            double dx = to.x - from.x, dy = to.y - from.y, dz = to.z - from.z;
            double h = Math.sqrt(dx * dx + dz * dz);
            float yaw = (float) (MathHelper.atan2(dz, dx) * 57.2957795) - 90f;
            float pitch = (float) -(MathHelper.atan2(dy, h) * 57.2957795);
            a.setYaw(yaw);
            a.setPitch(pitch);
            a.setHeadYaw(yaw);
            a.setBodyYaw(yaw);
        }
    }

    // ======================================================================
    /** One flying sonic shockwave. Straight line, fixed direction, swept collision, then crater. */
    private static final class Wave {
        final ServerWorld world;
        final LivingEntity attacker, victim;
        final SonicWaveConfig cfg = SonicWaveConfig.get();
        final Vec3d dir;
        Vec3d pos;
        double travelled;
        int life, budget;
        CraterDestroyer destroyer;

        Wave(ServerWorld world, LivingEntity attacker, LivingEntity victim, Vec3d start, Vec3d dir) {
            this.world = world;
            this.attacker = attacker;
            this.victim = victim;
            this.pos = start;
            this.dir = dir;
        }

        boolean tick() {
            life++;
            if (destroyer != null) return destroyer.tick() || life > 900; // crater phase
            if (life > 400) return true;
            budget = cfg.maxParticlesPerTick;

            double step = Math.min(cfg.shockwaveSpeed, cfg.shockwaveRange - travelled);
            Vec3d end = pos.add(dir.multiply(step));
            if (!world.getChunkManager().isChunkLoaded(MathHelper.floor(end.x) >> 4, MathHelper.floor(end.z) >> 4)) return true;

            BlockHitResult br = world.raycast(new RaycastContext(pos, end,
                    RaycastContext.ShapeType.COLLIDER, RaycastContext.FluidHandling.NONE, (Entity) null));
            boolean blocked = br.getType() != HitResult.Type.MISS;
            Vec3d segEnd = blocked ? br.getPos() : end;

            // swept hit test: the victim must be inside the wave's path THIS tick. Dodging = being out of it.
            Box sweep = new Box(pos, segEnd).expand(cfg.shockwaveSize);
            if (victim.isAlive() && !victim.isRemoved() && sweep.intersects(victim.getBoundingBox())) {
                visuals(pos, segEnd);
                hitVictim();
                return true;
            }

            visuals(pos, segEnd);
            travelled += pos.distanceTo(segEnd);
            pos = segEnd;

            if (blocked) {
                impactTerrain(br.getPos(), dir);
                return destroyer == null;
            }
            if (travelled >= cfg.shockwaveRange - 1e-3) {
                // max range reached in open air: impact on the ground below if there is some close by
                BlockHitResult g = world.raycast(new RaycastContext(pos, pos.add(0, -cfg.snapToGroundDistance, 0),
                        RaycastContext.ShapeType.COLLIDER, RaycastContext.FluidHandling.NONE, (Entity) null));
                if (g.getType() != HitResult.Type.MISS) {
                    impactTerrain(g.getPos(), new Vec3d(0, -1, 0));
                    return destroyer == null;
                }
                budget = spawn(world, ParticleTypes.SONIC_BOOM, pos, 1, 0, 0, 0, 0, budget);
                budget = spawn(world, ParticleTypes.CLOUD, pos, 15, 1, 1, 1, 0.1, budget);
                return true;
            }
            return false;
        }

        void hitVictim() {
            Vec3d at = center(victim);
            boolean attackerOk = attacker != null && !attacker.isRemoved() && attacker.isAlive();
            DamageSource src = attackerOk ? world.getDamageSources().mobAttack(attacker) : world.getDamageSources().generic();
            victim.damage(world, src, cfg.damage);   // vanilla hurt animation + sound on the victim

            if (victim.isAlive()) {
                Vec3d h = new Vec3d(dir.x, 0, dir.z);
                if (h.lengthSquared() < 1e-4) h = new Vec3d(1, 0, 0);
                h = h.normalize();
                victim.setVelocity(h.multiply(cfg.knockbackHorizontal).add(0, cfg.knockbackVertical, 0));
                if (victim instanceof ServerPlayerEntity sp) sp.networkHandler.sendPacket(new EntityVelocityUpdateS2CPacket(sp));
                victim.addStatusEffect(new StatusEffectInstance(StatusEffects.SLOWNESS, 20, 1));
            }
            sound(world, at, SoundEvents.ENTITY_WARDEN_SONIC_BOOM, 2.5f, 0.9f);
            sound(world, at, SoundEvents.ITEM_MACE_SMASH_GROUND_HEAVY, 2.0f, 0.7f);
            budget = spawn(world, ParticleTypes.EXPLOSION_EMITTER, at, 1, 0, 0, 0, 0, budget);
            budget = spawn(world, ParticleTypes.SONIC_BOOM, at, 1, 0, 0, 0, 0, budget);
            budget = spawn(world, ParticleTypes.CRIT, at, 20, 0.4, 0.5, 0.4, 0.4, budget);
            budget = spawn(world, ParticleTypes.CLOUD, at, 20, 0.5, 0.5, 0.5, 0.25, budget);
            shake(world, victim.getId(), at, 1.0f);
        }

        void impactTerrain(Vec3d at, Vec3d hitDir) {
            sound(world, at, SoundEvents.ENTITY_WARDEN_SONIC_BOOM, 3.0f, 0.7f);
            sound(world, at, SoundEvents.ITEM_MACE_SMASH_GROUND_HEAVY, 3.0f, 0.5f);
            sound(world, at, SoundEvents.ENTITY_LIGHTNING_BOLT_THUNDER, 3.0f, 0.6f);
            budget = spawn(world, ParticleTypes.EXPLOSION_EMITTER, at, 1, 0, 0, 0, 0, budget);
            budget = spawn(world, ParticleTypes.SONIC_BOOM, at, 1, 0, 0, 0, 0, budget);
            budget = spawn(world, ParticleTypes.CLOUD, at, 25, 1.2, 0.8, 1.2, 0.3, budget);
            shake(world, attacker == null ? -1 : attacker.getId(), at, 1.5f);
            if (cfg.terrainDestruction) {
                Vec3d c = at.add(hitDir.multiply(0.15)).add(0, -0.05, 0);
                destroyer = new CraterDestroyer(world, attacker, BlockPos.ofFloored(c));
            }
        }

        /** compressed ring + rings along the path + streaks: white-blue pressure wave look */
        void visuals(Vec3d from, Vec3d to) {
            Vec3d u0 = Math.abs(dir.y) > 0.95 ? new Vec3d(1, 0, 0) : new Vec3d(0, 1, 0);
            Vec3d right = dir.crossProduct(u0).normalize();
            Vec3d up = right.crossProduct(dir).normalize();
            double size = cfg.shockwaveSize;
            for (int k = 1; k <= 2; k++) {
                Vec3d c = from.add(to.subtract(from).multiply(k / 2.0));
                for (int i = 0; i < 8; i++) {
                    double ang = Math.PI * 2 * i / 8;
                    Vec3d p = c.add(right.multiply(Math.cos(ang) * size)).add(up.multiply(Math.sin(ang) * size));
                    budget = spawn(world, i % 2 == 0 ? ParticleTypes.ELECTRIC_SPARK : ParticleTypes.SNOWFLAKE,
                            p, 1, 0.02, 0.02, 0.02, 0.0, budget);
                }
                budget = streak(world, ParticleTypes.CLOUD, c.subtract(dir.multiply(1.5)), dir.multiply(-1), 0.5, budget);
            }
            if (life % 2 == 0) budget = spawn(world, ParticleTypes.SONIC_BOOM, to, 1, 0, 0, 0, 0, budget);
            budget = spawn(world, ParticleTypes.END_ROD, to, 2, 0.3, 0.3, 0.3, 0.02, budget);
        }
    }
}

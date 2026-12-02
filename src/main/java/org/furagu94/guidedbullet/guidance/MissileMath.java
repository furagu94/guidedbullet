package org.furagu94.guidedbullet.guidance;

import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

public final class MissileMath {
    private MissileMath() {
    }

    /**
     * 現在の進行方向ベクトルを、目標方向ベクトルへ最大旋回角速度 (度/秒) 以内で回転させます (20 TPS固定)。
     */
    public static Vec3 rotateTowards(Vec3 currentDir, Vec3 targetDir, float maxTurnDegPerSec) {
        Vector3f cur = new Vector3f((float) currentDir.x, (float) currentDir.y, (float) currentDir.z);
        Vector3f tgt = new Vector3f((float) targetDir.x, (float) targetDir.y, (float) targetDir.z);

        if (cur.lengthSquared() < 1.0e-8f || tgt.lengthSquared() < 1.0e-8f) {
            return currentDir;
        }
        cur.normalize();
        tgt.normalize();

        float dot = Math.max(-1.0f, Math.min(1.0f, cur.dot(tgt)));
        float angle = (float) Math.acos(dot);
        float maxStepRad = (float) Math.toRadians(maxTurnDegPerSec * 0.05); // 1 tick = 0.05s

        if (angle <= 1.0e-6f || angle <= maxStepRad) {
            return new Vec3(tgt.x, tgt.y, tgt.z);
        }

        Vector3f axis = new Vector3f();
        cur.cross(tgt, axis);

        // 180度真後ろ (反平行) 特異点対策
        if (axis.lengthSquared() < 1.0e-10f) {
            Vector3f refUp = (Math.abs(cur.y) < 0.99f)
                    ? new Vector3f(0.0f, 1.0f, 0.0f)
                    : new Vector3f(1.0f, 0.0f, 0.0f);
            cur.cross(refUp, axis);
        }
        axis.normalize();

        // 簡約ロドリゲス回転公式: v' = v*cos(a) + (k x v)*sin(a)
        float cosA = (float) Math.cos(maxStepRad);
        float sinA = (float) Math.sin(maxStepRad);
        Vector3f cross = new Vector3f();
        axis.cross(cur, cross);

        cur.mul(cosA).add(cross.mul(sinA)).normalize();
        return new Vec3(cur.x, cur.y, cur.z);
    }

    /**
     * 2つの方向ベクトルのなす角（度: 0.0 〜 180.0）を返します。
     */
    public static double angleDegreesBetween(Vec3 a, Vec3 b) {
        if (a.lengthSqr() < 1.0e-8 || b.lengthSqr() < 1.0e-8) {
            return 180.0;
        }
        double dot = Mth.clamp(a.normalize().dot(b.normalize()), -1.0, 1.0);
        return Math.toDegrees(Math.acos(dot));
    }

    /**
     * TaCZ EntityKineticBullet 準拠の角度規約 (atan2(+x, +z), atan2(+y, horiz)) で向きを更新し、
     * ±180度境界での補間逆回転を防ぎます。
     */
    public static void applyTaczRotation(Entity entity, Vec3 dir) {
        if (dir.lengthSqr() < 1.0e-8) {
            return;
        }
        double horiz = Math.sqrt(dir.x * dir.x + dir.z * dir.z);

        float newYRot = (horiz > 1.0e-5)
                ? (float) Math.toDegrees(Mth.atan2(dir.x, dir.z))
                : entity.getYRot();
        float newXRot = (float) Math.toDegrees(Mth.atan2(dir.y, horiz));

        float prevYRot = entity.getYRot();
        float diff = newYRot - prevYRot;
        while (diff < -180.0f) {
            prevYRot -= 360.0f;
            diff = newYRot - prevYRot;
        }
        while (diff >= 180.0f) {
            prevYRot += 360.0f;
            diff = newYRot - prevYRot;
        }

        entity.yRotO = prevYRot;
        entity.xRotO = entity.getXRot();
        entity.setYRot(newYRot);
        entity.setXRot(Mth.clamp(newXRot, -90.0f, 90.0f));
    }
}
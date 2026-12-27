package dev.holostats.util;
import com.github.retrooper.packetevents.util.Quaternion4f;
import com.github.retrooper.packetevents.util.Vector3d;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.util.Vector;
import org.joml.Quaternionf;
import org.joml.Vector3f;
public final class Math3D {
    private Math3D() {}
    public record Frame(Vector3d origin, float yaw, float pitch, float scale,
                        Vector right, Vector up, Vector forward) {

        public static Frame of(Location origin, float yaw, float pitch, float scale) {
            return of(new Vector3d(origin.getX(), origin.getY(), origin.getZ()), yaw, pitch, scale);
        }
        public static Frame of(Vector3d origin, float yaw, float pitch, float scale) {
            double yawRad = Math.toRadians(yaw);
            double pitchRad = Math.toRadians(pitch);
            double cosP = Math.cos(pitchRad);
            double sinP = Math.sin(pitchRad);
            double sinY = Math.sin(yawRad);
            double cosY = Math.cos(yawRad);
            Vector forward = new Vector(-sinY * cosP, -sinP, cosY * cosP).normalize();
            Vector right = new Vector(cosY, 0.0, sinY).normalize();
            Vector up = forward.clone().crossProduct(right).normalize();
            return new Frame(origin, yaw, pitch, scale, right, up, forward);
        }
        public Vector3d toWorld(double localX, double localY, double localZ) {
            double sx = localX * scale;
            double sy = localY * scale;
            double sz = localZ * scale;
            double wx = origin.x + right.getX() * sx + up.getX() * sy + forward.getX() * sz;
            double wy = origin.y + right.getY() * sx + up.getY() * sy + forward.getY() * sz;
            double wz = origin.z + right.getZ() * sx + up.getZ() * sy + forward.getZ() * sz;
            return new Vector3d(wx, wy, wz);
        }

        public Location toBukkitLocation(World world, double localX, double localY, double localZ) {
            Vector3d w = toWorld(localX, localY, localZ);
            return new Location(world, w.x, w.y, w.z, yaw, pitch);
        }
        public Frame child(double ox, double oy, double oz, float localYawAngle, float localPitchAngle) {
            Vector3d childOrigin = toWorld(ox, oy, oz);
            float childYaw = normalizeYaw(yaw - localYawAngle);
            float childPitch = clampPitch(pitch + localPitchAngle);
            return Frame.of(childOrigin, childYaw, childPitch, scale);
        }
    }
    public static float faceViewerYaw(float playerYaw) {
        return normalizeYaw(playerYaw + 180.0f);
    }
    public static float normalizeYaw(float yaw) {
        float y = yaw % 360.0f;
        if (y >= 180.0f) y -= 360.0f;
        if (y < -180.0f) y += 360.0f;
        return y;
    }
    public static float clampPitch(float pitch) {
        return Math.max(-89.0f, Math.min(89.0f, pitch));
    }

    public static float snapAngle45(float angle) {
        return normalizeYaw(Math.round(angle / 45.0f) * 45.0f);
    }
    public static Quaternion4f eulerDegreesToQuaternion(float yawDeg, float pitchDeg, float rollDeg) {
        Quaternionf q = new Quaternionf()
                .rotateY((float) Math.toRadians(-yawDeg))
                .rotateX((float) Math.toRadians(pitchDeg))
                .rotateZ((float) Math.toRadians(rollDeg));
        return new Quaternion4f(q.x, q.y, q.z, q.w);
    }
    public static Quaternion4f identityQuat() {
        return new Quaternion4f(0f, 0f, 0f, 1f);
    }
    public static com.github.retrooper.packetevents.util.Vector3f peVec(float x, float y, float z) {
        return new com.github.retrooper.packetevents.util.Vector3f(x, y, z);
    }
    public static Vector3f toJoml(com.github.retrooper.packetevents.util.Vector3f v) {
        return new Vector3f(v.x, v.y, v.z);
    }
    public record Hitbox3D(String id, Vector3d center, Vector right, Vector up, Vector forward,
                           double halfWidth, double halfHeight, boolean doubleSided) {

        public static Hitbox3D onFrame(String id, Frame frame, double localX, double localY, double localZ,
                                       double width, double height) {
            return new Hitbox3D(
                    id,
                    frame.toWorld(localX, localY, localZ),
                    frame.right(),
                    frame.up(),
                    frame.forward(),
                    (width * frame.scale()) * 0.5,
                    (height * frame.scale()) * 0.5,
                    true
            );
        }
        public double intersect(Vector rayOrigin, Vector rayDir, double maxDistance) {
            double denom = rayDir.dot(forward);
            if (Math.abs(denom) < 1e-6) return -1.0;
            if (!doubleSided && denom > 0) return -1.0;

            Vector diff = new Vector(
                    center.x - rayOrigin.getX(),
                    center.y - rayOrigin.getY(),
                    center.z - rayOrigin.getZ()
            );
            double t = diff.dot(forward) / denom;
            if (t < 0.0 || t > maxDistance) return -1.0;

            Vector hit = rayOrigin.clone().add(rayDir.clone().multiply(t));
            Vector rel = new Vector(hit.getX() - center.x, hit.getY() - center.y, hit.getZ() - center.z);
            double u = rel.dot(right);
            double v = rel.dot(up);
            if (Math.abs(u) <= halfWidth && Math.abs(v) <= halfHeight) {
                return t;
            }
            return -1.0;
        }
    }
    public static Vector rayPlaneHit(Vector rayOrigin, Vector rayDir, Vector3d planePoint, Vector planeNormal, double maxDist) {
        double denom = rayDir.dot(planeNormal);
        if (Math.abs(denom) < 1e-6) return null;
        Vector diff = new Vector(planePoint.x - rayOrigin.getX(), planePoint.y - rayOrigin.getY(), planePoint.z - rayOrigin.getZ());
        double t = diff.dot(planeNormal) / denom;
        if (t < 0.0 || t > maxDist) return null;
        return rayOrigin.clone().add(rayDir.clone().multiply(t));
    }
    public static double ease(String easingName, double t) {
        double clamped = Math.max(0.0, Math.min(1.0, t));
        if (easingName == null) return clamped;
        return switch (easingName.toLowerCase()) {
            case "sine", "sine-in-out" -> -(Math.cos(Math.PI * clamped) - 1.0) / 2.0;
            case "quad-out" -> 1.0 - (1.0 - clamped) * (1.0 - clamped);
            case "cubic-out" -> 1.0 - Math.pow(1.0 - clamped, 3.0);
            case "back-out" -> {
                double c1 = 1.70158;
                double c3 = c1 + 1.0;
                yield 1.0 + c3 * Math.pow(clamped - 1.0, 3.0) + c1 * Math.pow(clamped - 1.0, 2.0);
            }
            default -> clamped;
        };
    }
    public static float[] lookAtAngles(Vector3d from, Location to) {
        double dx = to.getX() - from.x;
        double dy = (to.getY() + 1.62) - (from.y + 1.62);
        double dz = to.getZ() - from.z;
        double horiz = Math.sqrt(dx * dx + dz * dz);
        float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
        float pitch = (float) Math.toDegrees(-Math.atan2(dy, Math.max(1e-6, horiz)));
        return new float[] { normalizeYaw(yaw), clampPitch(pitch) };
    }
}

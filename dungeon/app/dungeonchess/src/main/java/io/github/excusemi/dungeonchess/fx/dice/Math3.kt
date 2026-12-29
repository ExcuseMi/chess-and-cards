package io.github.excusemi.dungeonchess.fx.dice

import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** Small immutable 3D vector (pure Kotlin, used by the physics and its tests). */
data class Vec3(val x: Double, val y: Double, val z: Double) {
    operator fun plus(o: Vec3) = Vec3(x + o.x, y + o.y, z + o.z)
    operator fun minus(o: Vec3) = Vec3(x - o.x, y - o.y, z - o.z)
    operator fun times(s: Double) = Vec3(x * s, y * s, z * s)
    operator fun unaryMinus() = Vec3(-x, -y, -z)
    infix fun dot(o: Vec3) = x * o.x + y * o.y + z * o.z
    infix fun cross(o: Vec3) = Vec3(y * o.z - z * o.y, z * o.x - x * o.z, x * o.y - y * o.x)
    fun length() = sqrt(this dot this)
    fun normalized(): Vec3 { val l = length(); return if (l < 1e-12) this else this * (1.0 / l) }

    companion object {
        val ZERO = Vec3(0.0, 0.0, 0.0)
        val UP = Vec3(0.0, 0.0, 1.0)
    }
}

/** Unit quaternion for orientations: rotate(v) maps body coordinates to world coordinates. */
data class Quat(val w: Double, val x: Double, val y: Double, val z: Double) {
    operator fun times(o: Quat) = Quat(
        w * o.w - x * o.x - y * o.y - z * o.z,
        w * o.x + x * o.w + y * o.z - z * o.y,
        w * o.y - x * o.z + y * o.w + z * o.x,
        w * o.z + x * o.y - y * o.x + z * o.w,
    )

    fun conj() = Quat(w, -x, -y, -z)

    fun normalized(): Quat {
        val l = sqrt(w * w + x * x + y * y + z * z)
        return Quat(w / l, x / l, y / l, z / l)
    }

    fun rotate(v: Vec3): Vec3 {
        val u = Vec3(x, y, z)
        val t = (u cross v) * 2.0
        return v + t * w + (u cross t)
    }

    /** Rotation angle in radians (0..pi). */
    fun angle(): Double = 2 * acos(minOf(1.0, kotlin.math.abs(w)))

    /** Integrates a world-frame angular velocity [omega] (rad/s) over [dt]. */
    fun integrate(omega: Vec3, dt: Double): Quat {
        val a = omega.length() * dt
        if (a < 1e-12) return this
        return (axisAngle(omega, a) * this).normalized()
    }

    companion object {
        val IDENTITY = Quat(1.0, 0.0, 0.0, 0.0)

        fun axisAngle(axis: Vec3, angle: Double): Quat {
            val n = axis.normalized()
            val s = sin(angle / 2)
            return Quat(cos(angle / 2), n.x * s, n.y * s, n.z * s)
        }

        /** Shortest rotation taking unit vector [a] onto unit vector [b]. */
        fun between(a: Vec3, b: Vec3): Quat {
            val d = a dot b
            if (d > 1 - 1e-12) return IDENTITY
            if (d < -1 + 1e-12) {
                val ortho = if (kotlin.math.abs(a.x) < 0.9) Vec3(1.0, 0.0, 0.0) else Vec3(0.0, 1.0, 0.0)
                return axisAngle(a cross ortho, Math.PI)
            }
            return axisAngle(a cross b, acos(d))
        }

        /** Rotation matrix columns (ex, ey, ez) of an orthonormal right-handed frame to a quaternion. */
        fun fromFrame(ex: Vec3, ey: Vec3, ez: Vec3): Quat {
            val m00 = ex.x; val m10 = ex.y; val m20 = ex.z
            val m01 = ey.x; val m11 = ey.y; val m21 = ey.z
            val m02 = ez.x; val m12 = ez.y; val m22 = ez.z
            val tr = m00 + m11 + m22
            val q = if (tr > 0) {
                val s = sqrt(tr + 1.0) * 2
                Quat(0.25 * s, (m21 - m12) / s, (m02 - m20) / s, (m10 - m01) / s)
            } else if (m00 > m11 && m00 > m22) {
                val s = sqrt(1.0 + m00 - m11 - m22) * 2
                Quat((m21 - m12) / s, 0.25 * s, (m01 + m10) / s, (m02 + m20) / s)
            } else if (m11 > m22) {
                val s = sqrt(1.0 + m11 - m00 - m22) * 2
                Quat((m02 - m20) / s, (m01 + m10) / s, 0.25 * s, (m12 + m21) / s)
            } else {
                val s = sqrt(1.0 + m22 - m00 - m11) * 2
                Quat((m10 - m01) / s, (m02 + m20) / s, (m12 + m21) / s, 0.25 * s)
            }
            return q.normalized()
        }

        fun slerp(a: Quat, bIn: Quat, t: Double): Quat {
            var b = bIn
            var d = a.w * b.w + a.x * b.x + a.y * b.y + a.z * b.z
            if (d < 0) { b = Quat(-b.w, -b.x, -b.y, -b.z); d = -d }
            if (d > 0.9995) {
                return Quat(a.w + (b.w - a.w) * t, a.x + (b.x - a.x) * t, a.y + (b.y - a.y) * t, a.z + (b.z - a.z) * t).normalized()
            }
            val th = acos(d)
            val s = sin(th)
            val wa = sin((1 - t) * th) / s
            val wb = sin(t * th) / s
            return Quat(a.w * wa + b.w * wb, a.x * wa + b.x * wb, a.y * wa + b.y * wb, a.z * wa + b.z * wb)
        }
    }
}

package io.github.excusemi.dungeonchess.fx.dice

/**
 * A unit icosahedron with d20 numbering (opposite faces add up to 21).
 * Faces are wound counter-clockwise seen from outside; face i shows number [numbers][i].
 */
object Icosahedron {
    val vertices: List<Vec3>
    val faces: List<IntArray>
    val normals: List<Vec3>
    val numbers: IntArray

    private const val A = 0.5257311121191336
    private const val B = 0.8506508083520400
    init {
        // The die of the pictures (art/look/die.json): face i shows i + 1, its first corner is the top of the number.
        vertices = listOf(
            Vec3(0.0, A, B), Vec3(0.0, A, -B), Vec3(0.0, -A, B),
            Vec3(0.0, -A, -B), Vec3(A, B, 0.0), Vec3(A, -B, 0.0),
            Vec3(-A, B, 0.0), Vec3(-A, -B, 0.0), Vec3(B, 0.0, A),
            Vec3(-B, 0.0, A), Vec3(B, 0.0, -A), Vec3(-B, 0.0, -A))
        faces = listOf(
            intArrayOf(1, 3, 11), intArrayOf(0, 9, 2), intArrayOf(0, 6, 9), intArrayOf(1, 4, 10), intArrayOf(6, 11, 9),
            intArrayOf(1, 11, 6), intArrayOf(3, 5, 7), intArrayOf(0, 8, 4), intArrayOf(2, 7, 5), intArrayOf(4, 8, 10),
            intArrayOf(7, 9, 11), intArrayOf(1, 6, 4), intArrayOf(3, 7, 11), intArrayOf(0, 4, 6), intArrayOf(2, 5, 8),
            intArrayOf(5, 10, 8), intArrayOf(2, 9, 7), intArrayOf(3, 10, 5), intArrayOf(1, 10, 3), intArrayOf(0, 2, 8))
        normals = faces.map { (vertices[it[0]] + vertices[it[1]] + vertices[it[2]]).normalized() }
        numbers = IntArray(20) { it + 1 }
    }

    fun faceOf(number: Int): Int = numbers.indexOf(number)

    /** Index of the face whose normal points most along +z (up, toward the viewer) for orientation [q]. */
    fun topFace(q: Quat): Int = (0 until 20).maxBy { q.rotate(normals[it]).z }

    /** Orthonormal body frame of face [f] using its corner [corner] (0..2) as "up" of the number. */
    fun faceFrame(f: Int, corner: Int): Quat {
        val n = normals[f]
        val c = (vertices[faces[f][0]] + vertices[faces[f][1]] + vertices[faces[f][2]]) * (1.0 / 3)
        val u = (vertices[faces[f][corner]] - c).normalized()
        return Quat.fromFrame(u, n cross u, n)
    }

    /**
     * The three symmetry rotations B (body frame) with B * normal[from] = normal[to]. Since B maps the solid onto itself,
     * q * B has exactly the same shape as q, only other numbers.
     */
    fun symmetriesTaking(from: Int, to: Int): List<Quat> { val src = faceFrame(from, 0); return (0 until 3).map { faceFrame(to, it) * src.conj() } }

    /** How far the number on top is turned clockwise from upright for orientation [q], in radians. */
    fun tilt(q: Quat): Double {
        val v = q.rotate(vertices[faces[topFace(q)][0]])
        return kotlin.math.atan2(v.x, v.y)
    }
}

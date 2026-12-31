package com.example.effect.rainglass

import kotlin.random.Random

/**
 * A single droplet. While GROWING it sits still and absorbs nearby micro-drops.
 * Once heavy enough it becomes SLIDING and accelerates down, leaving a trail
 * of shrinking "child" circles behind it — that trail IS the streak, and
 * because each trail point has its own radius, the lens shader below draws
 * a real (if small) lens at every point instead of a flat painted line.
 */
data class Droplet(
    var x: Float,              // normalized 0..1, screen space
    var y: Float,
    var radius: Float,         // normalized to screen height
    var vy: Float = 0f,
    var state: State = State.GROWING,
    var age: Float = 0f
) {
    enum class State { GROWING, SLIDING, DEAD }
    val trail = ArrayDeque<TrailPoint>()
}

data class TrailPoint(var x: Float, var y: Float, var radius: Float, var life: Float)

class DropletSim(
    private val maxBodyDroplets: Int = 40,
    private val maxTrailPoints: Int = 140,
    private val aspect: Float = 0.5625f // height/width, correct if your view isn't 16:9
) {
    private val droplets = mutableListOf<Droplet>()
    private var spawnAccumulator = 0f

    // Tune these to change "rain intensity"
    var spawnRate = 6f              // droplets per second
    var minSpawnRadius = 0.006f
    var maxSpawnRadius = 0.014f
    var growThreshold = 0.026f      // radius at which a droplet starts sliding
    var gravity = 0.45f             // accel, normalized units/s^2
    var dragToVelocity = 0.6f       // how much of velocity converts to size growth (bigger drop = wider streak)
    var trailPointLifetime = 0.9f   // seconds a trail point stays visible before shader fades it

    fun update(dt: Float) {
        // Spawn new micro-droplets
        spawnAccumulator += dt * spawnRate
        while (spawnAccumulator >= 1f && droplets.size < maxBodyDroplets) {
            spawnAccumulator -= 1f
            droplets.add(
                Droplet(
                    x = Random.nextFloat(),
                    y = 1.0f - Random.nextFloat() * 0.3f, // bias spawns toward upper glass (near 1.0)
                    radius = Random.nextFloat() * (maxSpawnRadius - minSpawnRadius) + minSpawnRadius
                )
            )
        }

        val it = droplets.iterator()
        while (it.hasNext()) {
            val d = it.next()
            d.age += dt

            when (d.state) {
                Droplet.State.GROWING -> {
                    // Slow passive growth from mist/condensation
                    d.radius += dt * 0.002f
                    if (d.radius >= growThreshold) d.state = Droplet.State.SLIDING
                }
                Droplet.State.SLIDING -> {
                    d.vy += gravity * dt
                    // heavier (bigger) droplets fall faster but also drag more,
                    // which is what gives the slightly jittery real-glass motion
                    val jitter = (Random.nextFloat() - 0.5f) * 0.003f
                    d.x += jitter
                    d.y -= d.vy * dt // fall downward in OpenGL coordinates

                    // record a trail point behind it
                    if (d.trail.size < maxTrailPoints / maxBodyDroplets + 4) {
                        d.trail.addLast(
                            TrailPoint(d.x, d.y, d.radius * 0.55f, trailPointLifetime)
                        )
                    }
                    // As it slides it slowly loses a little mass to the trail
                    d.radius *= (1f - dt * 0.05f)
                    if (d.radius < minSpawnRadius * 0.6f) d.state = Droplet.State.DEAD
                }
                Droplet.State.DEAD -> {}
            }

            // age out trail points independently so they fade/shrink smoothly
            val ti = d.trail.iterator()
            while (ti.hasNext()) {
                val tp = ti.next()
                tp.life -= dt
                tp.radius *= (1f - dt * 0.15f)
                if (tp.life <= 0f) ti.remove()
            }

            if (d.state == Droplet.State.DEAD || d.y + d.radius < -0.1f) {
                it.remove()
            }
        }

        mergeOverlapping()
    }

    // Two droplets touching -> combine into one bigger droplet (mass-weighted),
    // which is the "big droplets forming" behavior you wanted.
    private fun mergeOverlapping() {
        for (i in droplets.indices) {
            val a = droplets.getOrNull(i) ?: continue
            if (a.state == Droplet.State.DEAD) continue
            for (j in droplets.indices.reversed()) {
                if (j <= i) break
                val b = droplets.getOrNull(j) ?: continue
                if (b.state == Droplet.State.DEAD) continue
                val dx = (a.x - b.x)
                val dy = (a.y - b.y) * aspect
                val dist = kotlin.math.sqrt(dx * dx + dy * dy)
                if (dist < (a.radius + b.radius) * 0.75f) {
                    // merge b into a, weighted by area (~mass)
                    val aArea = a.radius * a.radius
                    val bArea = b.radius * b.radius
                    val total = aArea + bArea
                    a.x = (a.x * aArea + b.x * bArea) / total
                    a.y = (a.y * aArea + b.y * bArea) / total
                    a.radius = kotlin.math.sqrt(total).coerceAtMost(0.05f)
                    a.vy = kotlin.math.max(a.vy, b.vy)
                    if (a.radius >= growThreshold) a.state = Droplet.State.SLIDING
                    droplets[j].state = Droplet.State.DEAD
                }
            }
        }
        droplets.removeAll { it.state == Droplet.State.DEAD }
    }

    /**
     * Flattens bodies + trail points into one float array for the shader uniform:
     * [x, y, radius, strength] per circle. strength = 1.0 for bodies,
     * fades 1.0->0.0 for trail points based on remaining life.
     * Returns (data, count).
     */
    fun buildUniformData(maxCircles: Int): Pair<FloatArray, Int> {
        val out = FloatArray(maxCircles * 4)
        var count = 0
        for (d in droplets) {
            if (count >= maxCircles) break
            out[count * 4] = d.x
            out[count * 4 + 1] = d.y
            out[count * 4 + 2] = d.radius
            out[count * 4 + 3] = 1f
            count++
        }
        outer@ for (d in droplets) {
            for (tp in d.trail) {
                if (count >= maxCircles) break@outer
                out[count * 4] = tp.x
                out[count * 4 + 1] = tp.y
                out[count * 4 + 2] = tp.radius
                out[count * 4 + 3] = (tp.life / trailPointLifetime).coerceIn(0f, 1f)
                count++
            }
        }
        return Pair(out, count)
    }
}

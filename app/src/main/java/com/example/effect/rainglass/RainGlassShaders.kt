package com.example.effect.rainglass

object RainGlassShaders {

    const val VERTEX = """
        attribute vec2 aPosition;
        varying vec2 vUv;
        void main() {
            vUv = vec2(aPosition.x * 0.5 + 0.5, 0.5 - aPosition.y * 0.5);
            gl_Position = vec4(aPosition, 0.0, 1.0);
        }
    """

    // MAX_CIRCLES must match DropletSim's maxCircles and the array size
    // allocated in the renderer. Keep this modest on low-end GPUs.
    const val FRAGMENT = """
        precision mediump float;
        varying vec2 vUv;

        uniform sampler2D uSharpTex;   // original photo, crisp
        uniform sampler2D uBlurTex;    // pre-blurred version (frosted glass base)
        uniform vec4 uCircles[96];     // x, y, radius, strength
        uniform int uCircleCount;
        uniform float uAspect;         // height / width
        uniform float uRefraction;     // 0.02 - 0.08 typical
        uniform float uEdgeHighlight;  // rim light strength, 0.1 - 0.4

        void main() {
            vec2 uv = vUv;
            vec2 p = vec2(uv.x, (1.0 - uv.y) * uAspect);

            float bestField = 0.0;
            vec2 bestNormal = vec2(0.0);
            float bestRadius = 0.0;
            float bestStrength = 0.0;
            float edge = 0.0;

            for (int i = 0; i < 96; i++) {
                if (i >= uCircleCount) break;
                vec4 c = uCircles[i];
                vec2 cp = vec2(c.x, c.y * uAspect);
                float r = max(c.z, 0.0001);
                vec2 d = (p - cp) / r;
                float dist = length(d);

                if (dist < 1.0) {
                    // proper sphere normal: this is what makes the lens react
                    // correctly to radius changes instead of being a fixed sprite
                    float nz = sqrt(max(1.0 - dot(d, d), 0.0));
                    float field = (1.0 - dist) * c.w;
                    if (field > bestField) {
                        bestField = field;
                        bestNormal = d; // xy component of sphere normal
                        bestRadius = r;
                        bestStrength = c.w;
                    }
                    // rim highlight where we're near the droplet edge
                    edge = max(edge, smoothstep(0.75, 1.0, dist) * (1.0 - smoothstep(1.0, 1.02, dist)) * c.w);
                }
            }

            vec3 color;
            if (bestField > 0.0) {
                // refract into the SHARP texture using the sphere normal ->
                // this is the "droplet = crystal clear window" effect
                vec2 refractOffset = vec2(bestNormal.x, -bestNormal.y) * uRefraction * bestStrength;
                vec2 sampleUv = clamp(uv + refractOffset, 0.0, 1.0);
                vec3 sharp = texture2D(uSharpTex, sampleUv).rgb;

                // slight fresnel-ish darkening/brightening for glassy shine
                float shine = pow(bestField, 3.0) * 0.15;
                color = sharp + vec3(shine);
                color += vec3(edge * uEdgeHighlight);
            } else {
                // frosted glass everywhere else
                color = texture2D(uBlurTex, uv).rgb;
            }

            gl_FragColor = vec4(color, 1.0);
        }
    """
}

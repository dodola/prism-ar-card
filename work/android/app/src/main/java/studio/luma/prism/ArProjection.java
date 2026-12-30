package studio.luma.prism;

/** Physical ARCore camera space -> unrotated CPU image pixels, shared with OpenCV. */
final class ArProjection {
    private ArProjection() {}

    // Keep panel geometry in sync with card_tracker.cpp::fitPose (card height = 1).
    private static final float SCALE = .9f / 138;

    /**
     * m is inverse(cameraPose) * imagePose in column-major OpenGL convention.
     * The image's X/Z axes point right/down. The camera looks along -Z with Y up.
     * The returned score estimates projection quality, not ARCore recognition probability.
     */
    static float project(float[] m, float width, float height, float fx, float fy,
                         float cx, float cy, int w, int h, float[] card, float[] panel) {
        if (!(width > 0 && height > 0 && fx > 0 && fy > 0 && w > 0 && h > 0)) return 0;
        float distance = (float)Math.sqrt(m[12]*m[12] + m[13]*m[13] + m[14]*m[14]);
        float facing = -(m[4]*m[12] + m[5]*m[13] + m[6]*m[14]) / distance;
        if (!(facing > .17f && m[14] < 0)) return 0;

        float right = width / 2, bottom = height / 2;
        float seam = right - .012f * height;
        float unit = SCALE * height;
        float limit = Math.max(w,h) * 4f;
        if (!quad(m, -right, right, bottom, fx, fy, cx, cy, limit, card)
                || !quad(m, seam - 7*unit, seam + 237*unit, 74*unit,
                         fx, fy, cx, cy, limit, panel)) return 0;

        // Signed area (the two diagonals). Reject vanishing or mirrored quads.
        float area = .5f * ((card[4]-card[0])*(card[7]-card[3])
                          - (card[5]-card[1])*(card[6]-card[2]));
        int shortSide = Math.min(w,h);
        float size = (float)Math.sqrt(area) / shortSide;
        if (!(size > .045f)) return 0;
        int visible = 0;
        for (int i=0; i<8; i+=2) {
            if (card[i]>=0 && card[i]<w && card[i+1]>=0 && card[i+1]<h) visible++;
        }
        if (visible == 0) return 0;
        return .45f + .35f*Math.min(1, facing) + .17f*Math.min(1, size/.30f)
                - .055f*(4-visible);
    }

    private static boolean quad(float[] m, float left, float right, float bottom,
                                float fx, float fy, float cx, float cy, float limit,
                                float[] xy) {
        for (int i=0; i<4; i++) {
            float x = i==0 || i==3 ? left : right;
            float z = i<2 ? -bottom : bottom;
            float depth = -(x*m[2] + z*m[10] + m[14]);
            if (!(depth > .001f)) return false;
            float u = cx + fx * (x*m[0] + z*m[8] + m[12]) / depth;
            float v = cy - fy * (x*m[1] + z*m[9] + m[13]) / depth;
            if (!(Math.abs(u)<limit && Math.abs(v)<limit)) return false;
            xy[2*i] = u;
            xy[2*i+1] = v;
        }
        return true;
    }
}

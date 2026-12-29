package gg.vape.module.render.knife;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import gg.vape.Vape;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.*;

public class BedrockKnifeModel {
    private final String modelResourcePath;
    private final String textureResourcePath;
    private int displayList = -1;
    private int textureId = -1;
    private boolean loaded = false;

    private static final String[] FACE_NAMES = new String[]{"north", "east", "south", "west", "up", "down"};
    private static final int[][] FACE_BITMASKS = new int[][]{
            {1, 0, 2, 3}, // north
            {5, 1, 3, 7}, // east
            {4, 5, 7, 6}, // south
            {0, 4, 6, 2}, // west
            {5, 4, 0, 1}, // up
            {3, 2, 6, 7}  // down
    };
    private static final float[][] FACE_NORMALS = new float[][]{
            {0.0f, 0.0f, -1.0f},
            {1.0f, 0.0f, 0.0f},
            {0.0f, 0.0f, 1.0f},
            {-1.0f, 0.0f, 0.0f},
            {0.0f, -1.0f, 0.0f},
            {0.0f, 1.0f, 0.0f}
    };

    public BedrockKnifeModel(String modelResourcePath, String textureResourcePath) {
        this.modelResourcePath = modelResourcePath;
        this.textureResourcePath = textureResourcePath;
    }

    public synchronized void load() {
        if (this.loaded) {
            return;
        }
        this.loaded = true;

        try {
            this.loadTexture();
            this.loadGeometry();
            Vape.debugLog("[BedrockKnife] Model pre-baked successfully: " + this.modelResourcePath);
        } catch (Throwable t) {
            Vape.logThrowable(t);
        }
    }

    private void loadTexture() {
        try {
            InputStream stream = BedrockKnifeModel.class.getResourceAsStream(this.textureResourcePath);
            if (stream == null) {
                byte[] bytes = Vape.readResource(this.textureResourcePath.startsWith("/") ? this.textureResourcePath.substring(1) : this.textureResourcePath);
                if (bytes != null && bytes.length > 0) {
                    stream = new java.io.ByteArrayInputStream(bytes);
                }
            }
            if (stream == null) {
                Vape.debugLog("[BedrockKnife] Texture resource not found: " + this.textureResourcePath);
                return;
            }

            BufferedImage image = ImageIO.read(stream);
            if (image == null) {
                return;
            }

            int width = image.getWidth();
            int height = image.getHeight();
            int[] pixels = new int[width * height];
            image.getRGB(0, 0, width, height, pixels, 0, width);

            ByteBuffer buffer = BufferUtils.createByteBuffer(width * height * 4);
            for (int y = 0; y < height; y++) {
                for (int x = 0; x < width; x++) {
                    int pixel = pixels[y * width + x];
                    buffer.put((byte) ((pixel >> 16) & 0xFF)); // Red
                    buffer.put((byte) ((pixel >> 8) & 0xFF));  // Green
                    buffer.put((byte) (pixel & 0xFF));         // Blue
                    buffer.put((byte) ((pixel >> 24) & 0xFF)); // Alpha
                }
            }
            buffer.flip();

            this.textureId = GL11.glGenTextures();
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, this.textureId);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_NEAREST);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_NEAREST);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL11.GL_CLAMP);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL11.GL_CLAMP);
            GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA8, width, height, 0, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, buffer);
        } catch (Throwable t) {
            Vape.logThrowable(t);
        }
    }

    private void loadGeometry() {
        try {
            InputStream stream = BedrockKnifeModel.class.getResourceAsStream(this.modelResourcePath);
            if (stream == null) {
                byte[] bytes = Vape.readResource(this.modelResourcePath.startsWith("/") ? this.modelResourcePath.substring(1) : this.modelResourcePath);
                if (bytes != null && bytes.length > 0) {
                    stream = new java.io.ByteArrayInputStream(bytes);
                }
            }
            if (stream == null) {
                Vape.debugLog("[BedrockKnife] Model resource not found: " + this.modelResourcePath);
                return;
            }

            JsonElement rootElem = JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8));
            if (!rootElem.isJsonObject()) return;
            JsonObject root = rootElem.getAsJsonObject();

            JsonArray geomArray = root.getAsJsonArray("minecraft:geometry");
            if (geomArray == null || geomArray.size() == 0) return;
            JsonObject geom = geomArray.get(0).getAsJsonObject();

            JsonObject desc = geom.getAsJsonObject("description");
            float texW = 64.0f;
            float texH = 64.0f;
            if (desc != null) {
                if (desc.has("texture_width")) texW = desc.get("texture_width").getAsFloat();
                if (desc.has("texture_height")) texH = desc.get("texture_height").getAsFloat();
            }

            JsonArray bonesArray = geom.getAsJsonArray("bones");
            if (bonesArray == null) return;

            // 1. Map all bones
            Map<String, JsonObject> boneMap = new LinkedHashMap<>();
            for (JsonElement bElem : bonesArray) {
                if (bElem.isJsonObject()) {
                    JsonObject bObj = bElem.getAsJsonObject();
                    if (bObj.has("name")) {
                        boneMap.put(bObj.get("name").getAsString(), bObj);
                    }
                }
            }

            // 2. Topological sort so parents come before children
            Map<String, Integer> nameToIndex = new LinkedHashMap<>();
            List<JsonObject> sortedBones = new ArrayList<>();
            Map<String, JsonObject> remaining = new LinkedHashMap<>(boneMap);
            while (!remaining.isEmpty()) {
                int countBefore = remaining.size();
                for (Iterator<Map.Entry<String, JsonObject>> it = remaining.entrySet().iterator(); it.hasNext(); ) {
                    Map.Entry<String, JsonObject> entry = it.next();
                    JsonObject obj = entry.getValue();
                    if (!obj.has("parent") || nameToIndex.containsKey(obj.get("parent").getAsString())) {
                        nameToIndex.put(entry.getKey(), sortedBones.size());
                        sortedBones.add(obj);
                        it.remove();
                    }
                }
                if (remaining.size() == countBefore) {
                    // Cyclic or missing parent fallback: add rest
                    for (Map.Entry<String, JsonObject> entry : remaining.entrySet()) {
                        nameToIndex.put(entry.getKey(), sortedBones.size());
                        sortedBones.add(entry.getValue());
                    }
                    remaining.clear();
                    break;
                }
            }

            // 3. Compute relative pivots and cumulative bone matrices
            Mat4[] boneMats = new Mat4[sortedBones.size()];
            for (int i = 0; i < sortedBones.size(); i++) {
                JsonObject bObj = sortedBones.get(i);
                int parentIdx = bObj.has("parent") ? nameToIndex.getOrDefault(bObj.get("parent").getAsString(), -1) : -1;
                float[] pivot = getVec3(bObj, "pivot", 0.0f);
                float[] rot = getVec3(bObj, "rotation", 0.0f);
                float[] parentPivot = parentIdx < 0 ? new float[]{0.0f, 24.0f, 0.0f} : getVec3(sortedBones.get(parentIdx), "pivot", 0.0f);

                float[] relPivot = new float[]{
                        (pivot[0] - parentPivot[0]) / 16.0f,
                        (parentPivot[1] - pivot[1]) / 16.0f,
                        (pivot[2] - parentPivot[2]) / 16.0f
                };

                Mat4 m = parentIdx < 0 ? new Mat4() : new Mat4(boneMats[parentIdx]);
                m.translate(relPivot[0], relPivot[1], relPivot[2]);
                m.rotateZYX((float) Math.toRadians(rot[2]), (float) Math.toRadians(rot[1]), (float) Math.toRadians(rot[0]));
                boneMats[i] = m;
            }

            // 4. Generate all knife quads
            List<BakedQuad> quads = new ArrayList<>();
            float minX = Float.MAX_VALUE, maxX = -Float.MAX_VALUE;
            float minY = Float.MAX_VALUE, maxY = -Float.MAX_VALUE;
            float minZ = Float.MAX_VALUE, maxZ = -Float.MAX_VALUE;

            for (int i = 0; i < sortedBones.size(); i++) {
                JsonObject bObj = sortedBones.get(i);
                String name = bObj.get("name").getAsString().toLowerCase();
                // Skip player hand/arm meshes
                if (name.contains("hand") || name.contains("arm") || name.equals("camera") || name.contains("view")) {
                    continue;
                }
                if (!bObj.has("cubes") || !bObj.get("cubes").isJsonArray()) {
                    continue;
                }

                Mat4 boneMat = boneMats[i];
                float[] bonePivot = getVec3(bObj, "pivot", 0.0f);

                for (JsonElement cElem : bObj.getAsJsonArray("cubes")) {
                    if (!cElem.isJsonObject()) continue;
                    JsonObject cObj = cElem.getAsJsonObject();
                    float[] origin = getVec3(cObj, "origin", 0.0f);
                    float[] size = getVec3(cObj, "size", 0.0f);
                    float[] cubePivot = cObj.has("pivot") ? getVec3(cObj, "pivot", 0.0f) : bonePivot;
                    float[] cubeRot = getVec3(cObj, "rotation", 0.0f);
                    float inflate = cObj.has("inflate") ? cObj.get("inflate").getAsFloat() : 0.0f;

                    Mat4 cubeMat = new Mat4();
                    cubeMat.translate(
                            (cubePivot[0] - bonePivot[0]) / 16.0f,
                            (bonePivot[1] - cubePivot[1]) / 16.0f,
                            (cubePivot[2] - bonePivot[2]) / 16.0f
                    );
                    cubeMat.rotateZYX(
                            (float) Math.toRadians(cubeRot[2]),
                            (float) Math.toRadians(cubeRot[1]),
                            (float) Math.toRadians(cubeRot[0])
                    );

                    Mat4 fullCubeMat = boneMat.mul(cubeMat);

                    JsonElement uvElem = cObj.get("uv");
                    if (uvElem == null) continue;

                    float[][] boxUvs = null;
                    if (uvElem.isJsonArray()) {
                        float u0 = uvElem.getAsJsonArray().get(0).getAsFloat();
                        float v0 = uvElem.getAsJsonArray().get(1).getAsFloat();
                        float sx = size[0];
                        float sy = size[1];
                        float sz = size[2];
                        boxUvs = new float[][]{
                                {u0 + sz, v0 + sz, sx, sy},
                                {u0 + sz + sx, v0 + sz, sz, sy},
                                {u0 + 2.0f * sz + sx, v0 + sz, sx, sy},
                                {u0, v0 + sz, sz, sy},
                                {u0 + sz, v0, sx, sz},
                                {u0 + sz + sx, v0 + sz, sx, -sz}
                        };
                    }

                    for (int f = 0; f < 6; f++) {
                        int uvRotSteps = 0;
                        float[] faceUv;
                        if (boxUvs != null) {
                            faceUv = boxUvs[f];
                        } else if (uvElem.isJsonObject()) {
                            JsonObject uvObj = uvElem.getAsJsonObject();
                            String fName = FACE_NAMES[f];
                            if (!uvObj.has(fName)) continue;
                            JsonObject fObj = uvObj.getAsJsonObject(fName);
                            if (!fObj.has("uv") || !fObj.has("uv_size")) continue;
                            JsonArray uArr = fObj.getAsJsonArray("uv");
                            JsonArray sArr = fObj.getAsJsonArray("uv_size");
                            if (fObj.has("uv_rotation")) {
                                uvRotSteps = Math.floorMod(Math.round(fObj.get("uv_rotation").getAsFloat() / 90.0f), 4);
                            }
                            faceUv = new float[]{
                                    uArr.get(0).getAsFloat(), uArr.get(1).getAsFloat(),
                                    sArr.get(0).getAsFloat(), sArr.get(1).getAsFloat()
                            };
                        } else {
                            continue;
                        }

                        float[] norm = fullCubeMat.transformDir(FACE_NORMALS[f][0], FACE_NORMALS[f][1], FACE_NORMALS[f][2]);
                        float nLen = (float) Math.sqrt(norm[0] * norm[0] + norm[1] * norm[1] + norm[2] * norm[2]);
                        if (nLen > 1e-6f) {
                            norm[0] /= nLen; norm[1] /= nLen; norm[2] /= nLen;
                        }

                        BakedQuad q = new BakedQuad(norm[0], norm[1], norm[2]);

                        for (int v = 0; v < 4; v++) {
                            int mask = FACE_BITMASKS[f][v];
                            float vx = origin[0] - cubePivot[0] + ((mask & 1) == 0 ? -inflate : size[0] + inflate);
                            float vy = cubePivot[1] - origin[1] - size[1] + ((mask & 2) == 0 ? -inflate : size[1] + inflate);
                            float vz = origin[2] - cubePivot[2] + ((mask & 4) == 0 ? -inflate : size[2] + inflate);

                            float[] p = fullCubeMat.transform(vx / 16.0f, vy / 16.0f, vz / 16.0f);
                            q.x[v] = p[0];
                            q.y[v] = p[1];
                            q.z[v] = p[2];

                            minX = Math.min(minX, p[0]); maxX = Math.max(maxX, p[0]);
                            minY = Math.min(minY, p[1]); maxY = Math.max(maxY, p[1]);
                            minZ = Math.min(minZ, p[2]); maxZ = Math.max(maxZ, p[2]);

                            int uvIndex = Math.floorMod(v - uvRotSteps, 4);
                            q.u[v] = (faceUv[0] + (uvIndex != 0 && uvIndex != 3 ? 0.0f : faceUv[2])) / texW;
                            q.v[v] = (faceUv[1] + (uvIndex >= 2 ? faceUv[3] : 0.0f)) / texH;
                        }

                        quads.add(q);
                    }
                }
            }

            // 5. Center the knife handle precisely at (0, 0, 0)
            float gripX = (minX + maxX) / 2.0f;
            float gripY = (minY + maxY) / 2.0f;
            float gripZ = maxZ - 0.12f;

            for (BakedQuad q : quads) {
                for (int v = 0; v < 4; v++) {
                    q.x[v] -= gripX;
                    q.y[v] -= gripY;
                    q.z[v] -= gripZ;
                }
            }

            // 6. Compile into a single OpenGL Display List
            this.displayList = GL11.glGenLists(1);
            GL11.glNewList(this.displayList, GL11.GL_COMPILE);
            GL11.glBegin(GL11.GL_QUADS);
            for (BakedQuad q : quads) {
                GL11.glNormal3f(q.nx, q.ny, q.nz);
                for (int v = 0; v < 4; v++) {
                    GL11.glTexCoord2f(q.u[v], q.v[v]);
                    GL11.glVertex3f(q.x[v], q.y[v], q.z[v]);
                }
            }
            GL11.glEnd();
            GL11.glEndList();

        } catch (Throwable t) {
            Vape.logThrowable(t);
        }
    }

    public void render() {
        if (!this.loaded) {
            this.load();
        }
        if (this.displayList < 0) {
            return;
        }

        GL11.glEnable(GL11.GL_TEXTURE_2D);
        if (this.textureId >= 0) {
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, this.textureId);
        }
        GL11.glColor4f(1.0f, 1.0f, 1.0f, 1.0f);
        GL11.glCallList(this.displayList);
    }

    private static float[] getVec3(JsonObject o, String key, float def) {
        if (!o.has(key) || !o.get(key).isJsonArray()) {
            return new float[]{def, def, def};
        }
        JsonArray a = o.getAsJsonArray(key);
        float x = a.size() > 0 ? a.get(0).getAsFloat() : def;
        float y = a.size() > 1 ? a.get(1).getAsFloat() : def;
        float z = a.size() > 2 ? a.get(2).getAsFloat() : def;
        return new float[]{x, y, z};
    }

    private static class BakedQuad {
        final float nx, ny, nz;
        final float[] x = new float[4];
        final float[] y = new float[4];
        final float[] z = new float[4];
        final float[] u = new float[4];
        final float[] v = new float[4];

        BakedQuad(float nx, float ny, float nz) {
            this.nx = nx;
            this.ny = ny;
            this.nz = nz;
        }
    }

    private static class Mat4 {
        float m00 = 1, m01 = 0, m02 = 0, m03 = 0;
        float m10 = 0, m11 = 1, m12 = 0, m13 = 0;
        float m20 = 0, m21 = 0, m22 = 1, m23 = 0;
        float m30 = 0, m31 = 0, m32 = 0, m33 = 1;

        Mat4() {}

        Mat4(Mat4 o) {
            this.m00 = o.m00; this.m01 = o.m01; this.m02 = o.m02; this.m03 = o.m03;
            this.m10 = o.m10; this.m11 = o.m11; this.m12 = o.m12; this.m13 = o.m13;
            this.m20 = o.m20; this.m21 = o.m21; this.m22 = o.m22; this.m23 = o.m23;
            this.m30 = o.m30; this.m31 = o.m31; this.m32 = o.m32; this.m33 = o.m33;
        }

        void translate(float x, float y, float z) {
            this.m03 += this.m00 * x + this.m01 * y + this.m02 * z;
            this.m13 += this.m10 * x + this.m11 * y + this.m12 * z;
            this.m23 += this.m20 * x + this.m21 * y + this.m22 * z;
            this.m33 += this.m30 * x + this.m31 * y + this.m32 * z;
        }

        void rotateZ(float a) {
            float c = (float) Math.cos(a), s = (float) Math.sin(a);
            float a0 = this.m00, a1 = this.m10, a2 = this.m20, a3 = this.m30;
            float b0 = this.m01, b1 = this.m11, b2 = this.m21, b3 = this.m31;
            this.m00 = a0 * c + b0 * s; this.m10 = a1 * c + b1 * s; this.m20 = a2 * c + b2 * s; this.m30 = a3 * c + b3 * s;
            this.m01 = -a0 * s + b0 * c; this.m11 = -a1 * s + b1 * c; this.m21 = -a2 * s + b2 * c; this.m31 = -a3 * s + b3 * c;
        }

        void rotateY(float a) {
            float c = (float) Math.cos(a), s = (float) Math.sin(a);
            float a0 = this.m00, a1 = this.m10, a2 = this.m20, a3 = this.m30;
            float b0 = this.m02, b1 = this.m12, b2 = this.m22, b3 = this.m32;
            this.m00 = a0 * c - b0 * s; this.m10 = a1 * c - b1 * s; this.m20 = a2 * c - b2 * s; this.m30 = a3 * c - b3 * s;
            this.m02 = a0 * s + b0 * c; this.m12 = a1 * s + b1 * c; this.m22 = a2 * s + b2 * c; this.m32 = a3 * s + b3 * c;
        }

        void rotateX(float a) {
            float c = (float) Math.cos(a), s = (float) Math.sin(a);
            float a0 = this.m01, a1 = this.m11, a2 = this.m21, a3 = this.m31;
            float b0 = this.m02, b1 = this.m12, b2 = this.m22, b3 = this.m32;
            this.m01 = a0 * c + b0 * s; this.m11 = a1 * c + b1 * s; this.m21 = a2 * c + b2 * s; this.m31 = a3 * c + b3 * s;
            this.m02 = -a0 * s + b0 * c; this.m12 = -a1 * s + b1 * c; this.m22 = -a2 * s + b2 * c; this.m32 = -a3 * s + b3 * c;
        }

        void rotateZYX(float rz, float ry, float rx) {
            this.rotateZ(rz);
            this.rotateY(ry);
            this.rotateX(rx);
        }

        Mat4 mul(Mat4 o) {
            Mat4 r = new Mat4();
            r.m00 = this.m00*o.m00 + this.m01*o.m10 + this.m02*o.m20 + this.m03*o.m30;
            r.m01 = this.m00*o.m01 + this.m01*o.m11 + this.m02*o.m21 + this.m03*o.m31;
            r.m02 = this.m00*o.m02 + this.m01*o.m12 + this.m02*o.m22 + this.m03*o.m32;
            r.m03 = this.m00*o.m03 + this.m01*o.m13 + this.m02*o.m23 + this.m03*o.m33;

            r.m10 = this.m10*o.m00 + this.m11*o.m10 + this.m12*o.m20 + this.m13*o.m30;
            r.m11 = this.m10*o.m01 + this.m11*o.m11 + this.m12*o.m21 + this.m13*o.m31;
            r.m12 = this.m10*o.m02 + this.m11*o.m12 + this.m12*o.m22 + this.m13*o.m32;
            r.m13 = this.m10*o.m03 + this.m11*o.m13 + this.m12*o.m23 + this.m13*o.m33;

            r.m20 = this.m20*o.m00 + this.m21*o.m10 + this.m22*o.m20 + this.m23*o.m30;
            r.m21 = this.m20*o.m01 + this.m21*o.m11 + this.m22*o.m21 + this.m23*o.m31;
            r.m22 = this.m20*o.m02 + this.m21*o.m12 + this.m22*o.m22 + this.m23*o.m32;
            r.m23 = this.m20*o.m03 + this.m21*o.m13 + this.m22*o.m23 + this.m23*o.m33;

            r.m30 = this.m30*o.m00 + this.m31*o.m10 + this.m32*o.m20 + this.m33*o.m30;
            r.m31 = this.m30*o.m01 + this.m31*o.m11 + this.m32*o.m21 + this.m33*o.m31;
            r.m32 = this.m30*o.m02 + this.m31*o.m12 + this.m32*o.m22 + this.m33*o.m32;
            r.m33 = this.m30*o.m03 + this.m31*o.m13 + this.m32*o.m23 + this.m33*o.m33;
            return r;
        }

        float[] transform(float x, float y, float z) {
            return new float[]{
                    this.m00 * x + this.m01 * y + this.m02 * z + this.m03,
                    this.m10 * x + this.m11 * y + this.m12 * z + this.m13,
                    this.m20 * x + this.m21 * y + this.m22 * z + this.m23
            };
        }

        float[] transformDir(float x, float y, float z) {
            return new float[]{
                    this.m00 * x + this.m01 * y + this.m02 * z,
                    this.m10 * x + this.m11 * y + this.m12 * z,
                    this.m20 * x + this.m21 * y + this.m22 * z
            };
        }
    }
}

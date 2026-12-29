package gg.vape.module.render.larp;

import gg.vape.Vape;
import gg.vape.mapping.MappedClasses;
import gg.vape.mapping.Mapping;
import gg.vape.mapping.MappingField;
import gg.vape.mapping.MappingMethod;
import gg.vape.wrapper.impl.EntityPlayerSP;
import gg.vape.wrapper.impl.ItemArmor;
import gg.vape.wrapper.impl.ItemStack;
import gg.vape.wrapper.impl.ModelBiped;
import gg.vape.wrapper.impl.Minecraft;
import gg.vape.wrapper.impl.PlayerModel;
import gg.vape.wrapper.impl.RenderManager;
import gg.vape.wrapper.impl.RenderPlayer;
import gg.vape.wrapper.impl.ResourceLocation;
import gg.vape.wrapper.impl.TextureObject;
import java.lang.reflect.Array;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL20;

/**
 * f0 Ghost Echo lifecycle, using detached vanilla 1.8.9 player models.
 * Native ModelBox UVs and posed vertices are copied into immutable CPU meshes;
 * neither the live player nor any shared renderer/model is changed or retained.
 */
public final class LarpGhostEcho {
    public double interval = 1.2, lifetime = 2.4, opacity = .45;
    public int maxGhosts = 6, color = 0xFFFF3376;
    public String style = "Original", fade = "Smooth";
    public boolean bloom = true;

    private final Deque<Echo> echoes = new ArrayDeque<Echo>();
    private boolean requested;
    private Object world, player;
    private LarpGfx.V3 lastPosition;
    private double lastCapture, lastClock = Double.NaN;
    private Access access;
    private boolean captureFailed, shaderFailed, captureLogged;
    private double nextCaptureAttempt;
    private int program, materialUniform, tintUniform, alphaUniform;

    /** Also safe from the enable/disable thread: ghosts own no GL allocations. */
    public synchronized void clear() {
        echoes.clear();
        requested = false;
        lastPosition = null;
        lastCapture = 0;
        lastClock = Double.NaN;
        nextCaptureAttempt = 0;
        captureFailed = captureLogged = false;
        world = player = null;
    }

    /** f0.Z only requests preparation; model/texture work stays on the render thread. */
    public synchronized void tick() {
        try {
            EntityPlayerSP me = Minecraft.thePlayer();
            if (me == null || me.isNull() || Minecraft.theWorld().isNull() || me.isDead()) {
                clear();
                return;
            }
            requested = true;
        } catch (Throwable failure) {
            clear();
        }
    }

    public synchronized boolean isEmpty() {
        return echoes.isEmpty();
    }

    /** The time argument belongs to the other trails; Ghost Echo uses game time. */
    public synchronized void render(LarpGfx.Cam cam, float partialTicks, double time) {
        try {
            EntityPlayerSP me = Minecraft.thePlayer();
            if (me == null || me.isNull() || Minecraft.theWorld().isNull() || me.isDead()) {
                clear();
                return;
            }
            if (access == null) {
                if (captureFailed) return;
                access = new Access();
            }
            if (!access.alive.invokeBoolean(me.getObject())) {
                clear();
                return;
            }
            boolean capture = requested;
            requested = false;
            Object currentWorld = Minecraft.theWorld().getObject();
            Object currentPlayer = me.getObject();
            double now = (me.l() + clamp(partialTicks, 0, 1)) / 20.0;
            if (world != currentWorld || player != currentPlayer
                    || (!Double.isNaN(lastClock) && now < lastClock - .0001)) {
                clear();
                world = currentWorld;
                player = currentPlayer;
                capture = true;
            }
            lastClock = now;
            prune(now);
            if (capture && !captureFailed) prepare(me, now);
            if (echoes.isEmpty() || cam == null || cam.pos == null) return;
            draw(cam, now);
        } catch (Throwable failure) {
            if (!captureFailed) Vape.logThrowable(failure);
            captureFailed = true;
        }
    }

    private void prepare(EntityPlayerSP me, double now) throws Exception {
        LarpGfx.V3 position = new LarpGfx.V3(me.z(), me.N(), me.h());
        if (lastPosition == null) {
            lastPosition = position;
            lastCapture = now;
            return;
        }
        double distance = lastPosition.distSq(position);
        if (distance > 64) {
            echoes.clear();
            lastPosition = position;
            lastCapture = now;
            return;
        }
        if (now - lastCapture + 1.0E-9 < clamp(interval, .01, 60) || distance < .04) return;
        Echo echo = access.capture(me, position, now, clamp(lifetime, .01, 60));
        if (echo != null) {
            echoes.addLast(echo);
            lastPosition = position;
            lastCapture = now;
        }
        limit();
    }

    private void prune(double now) {
        for (Iterator<Echo> it = echoes.iterator(); it.hasNext();) {
            Echo echo = it.next();
            if (now < echo.born || now - echo.born >= echo.life) it.remove();
        }
        limit();
    }

    private void limit() {
        int count = Math.max(1, Math.min(12, maxGhosts));
        while (echoes.size() > count) echoes.removeFirst();
    }

    private void draw(LarpGfx.Cam cam, double now) {
        int oldProgram = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM);
        int oldActive = GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE);
        int oldMode = GL11.glGetInteger(GL11.GL_MATRIX_MODE);
        GL11.glPushAttrib(GL11.GL_ALL_ATTRIB_BITS);
        GL11.glMatrixMode(GL11.GL_MODELVIEW);
        GL11.glPushMatrix();
        try {
            if (!ensureShader()) return;
            // Direct GL only in this scope: Minecraft's cached states remain untouched.
            GL13.glActiveTexture(GL13.GL_TEXTURE0);
            GL11.glEnable(GL11.GL_TEXTURE_2D);
            GL11.glDisable(GL11.GL_LIGHTING);
            GL11.glDisable(GL11.GL_FOG);
            GL11.glDisable(GL11.GL_ALPHA_TEST);
            GL11.glEnable(GL11.GL_BLEND);
            GL11.glEnable(GL11.GL_DEPTH_TEST);
            GL11.glDepthFunc(GL11.GL_LEQUAL);
            GL11.glDepthMask(false);
            GL11.glEnable(GL11.GL_CULL_FACE);
            GL11.glCullFace(GL11.GL_BACK);
            GL11.glFrontFace(GL11.GL_CCW);
            GL20.glUseProgram(program);
            GL20.glUniform1i(materialUniform, material());
            int tint = "Theme Tint".equals(style) ? LarpGfx.THEME_A : color;
            GL20.glUniform3f(tintUniform, (tint >> 16 & 255) / 255f,
                    (tint >> 8 & 255) / 255f, (tint & 255) / 255f);
            for (Echo echo : echoes) {
                if (echo.position.distSq(cam.pos) > 2304) continue;
                double age = clamp((now - echo.born) / echo.life, 0, 1);
                double remaining = 1 - age;
                double alpha = clamp(opacity, 0, 1)
                        * ("Linear".equals(fade) ? remaining : LarpGfx.smooth(remaining));
                if (alpha <= 0) continue;
                GL11.glPushMatrix();
                try {
                    GL11.glTranslated(echo.position.x - cam.pos.x,
                            echo.position.y - cam.pos.y, echo.position.z - cam.pos.z);
                    GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
                    GL20.glUniform1f(alphaUniform, (float) alpha);
                    echo.draw();
                    if (bloom) {
                        // Separate model-shaped emissive submission at the source's half alpha.
                        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE);
                        GL20.glUniform1f(alphaUniform, (float) (alpha * .5));
                        echo.draw();
                    }
                } finally {
                    GL11.glPopMatrix();
                }
            }
        } finally {
            GL20.glUseProgram(oldProgram);
            GL11.glMatrixMode(GL11.GL_MODELVIEW);
            GL11.glPopMatrix();
            GL11.glPopAttrib();
            GL13.glActiveTexture(oldActive);
            GL11.glMatrixMode(oldMode);
        }
    }

    private int material() {
        if ("Silhouette".equals(style)) return 3;
        if ("Hologram".equals(style)) return 2;
        if ("Theme Tint".equals(style) || "Custom Tint".equals(style)) return 1;
        return 0;
    }

    private boolean ensureShader() {
        if (program != 0) return true;
        if (shaderFailed) return false;
        int vertex = 0, fragment = 0, linked = 0;
        try {
            vertex = compile(GL20.GL_VERTEX_SHADER, "#version 120\n"
                    + "varying vec2 uv; varying vec3 normal; varying vec4 base;\n"
                    + "void main(){gl_Position=gl_ModelViewProjectionMatrix*gl_Vertex;"
                    + "uv=gl_MultiTexCoord0.xy;normal=gl_Normal; base=gl_Color;}\n");
            fragment = compile(GL20.GL_FRAGMENT_SHADER, "#version 120\n"
                    + "uniform sampler2D skin; uniform int material; uniform vec3 tint;"
                    + "uniform float opacity; varying vec2 uv; varying vec3 normal; varying vec4 base;\n"
                    + "void main(){vec4 s=texture2D(skin,uv);if(s.a<.1)discard;"
                    + "vec3 c=base.rgb; if(material==1||material==2)c=mix(c,tint,.85);"
                    + "if(material==3){gl_FragColor=vec4(tint,s.a*base.a*opacity);return;}"
                    + "if(material==2){float stripe=.72+.28*sin(gl_FragCoord.y*1.6);"
                    + "gl_FragColor=vec4(mix(s.rgb,vec3(1.),.75)*c,s.a*base.a*opacity*stripe);return;}"
                    + "vec3 n=normalize(normal);float light=.58+.3*max(dot(n,normalize(vec3(-.3,.85,.45))),0.)"
                    + "+.12*max(dot(n,normalize(vec3(.8,.2,-.6))),0.);"
                    + "gl_FragColor=vec4(s.rgb*c*light,s.a*base.a*opacity);}\n");
            linked = GL20.glCreateProgram();
            GL20.glAttachShader(linked, vertex);
            GL20.glAttachShader(linked, fragment);
            GL20.glLinkProgram(linked);
            if (GL20.glGetProgrami(linked, GL20.GL_LINK_STATUS) == GL11.GL_FALSE)
                throw new IllegalStateException("Ghost Echo shader: " + GL20.glGetProgramInfoLog(linked, 2048));
            GL20.glUseProgram(linked);
            GL20.glUniform1i(GL20.glGetUniformLocation(linked, "skin"), 0);
            materialUniform = GL20.glGetUniformLocation(linked, "material");
            tintUniform = GL20.glGetUniformLocation(linked, "tint");
            alphaUniform = GL20.glGetUniformLocation(linked, "opacity");
            program = linked;
            linked = 0;
            return true;
        } catch (Throwable failure) {
            shaderFailed = true;
            Vape.logThrowable(failure);
            return false;
        } finally {
            if (vertex != 0) GL20.glDeleteShader(vertex);
            if (fragment != 0) GL20.glDeleteShader(fragment);
            if (linked != 0) GL20.glDeleteProgram(linked);
        }
    }

    private static int compile(int type, String source) {
        int shader = GL20.glCreateShader(type);
        try {
            GL20.glShaderSource(shader, source);
            GL20.glCompileShader(shader);
            if (GL20.glGetShaderi(shader, GL20.GL_COMPILE_STATUS) == GL11.GL_FALSE)
                throw new IllegalStateException("Ghost Echo shader: " + GL20.glGetShaderInfoLog(shader, 2048));
            return shader;
        } catch (Throwable failure) {
            GL20.glDeleteShader(shader);
            throw failure;
        }
    }

    private static double clamp(double value, double low, double high) {
        return Double.isNaN(value) ? low : Math.max(low, Math.min(high, value));
    }

    private static final class Echo {
        final LarpGfx.V3 position;
        final double born, life;
        final Mesh[] meshes;
        Echo(LarpGfx.V3 position, double born, double life, List<Mesh> meshes) {
            this.position = position;
            this.born = born;
            this.life = life;
            this.meshes = meshes.toArray(new Mesh[meshes.size()]);
        }
        void draw() {
            for (Mesh mesh : meshes) mesh.draw();
        }
    }

    private static final class Mesh {
        final int texture;
        final float[] data;
        final int color;
        Mesh(int texture, List<Float> vertices, int color) {
            this.texture = texture;
            this.color = color;
            this.data = new float[vertices.size()];
            for (int i = 0; i < data.length; ++i) data[i] = vertices.get(i);
        }
        void draw() {
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, texture);
            LarpGfx.color(color);
            GL11.glBegin(GL11.GL_QUADS);
            try {
                for (int i = 0; i < data.length; i += 8) {
                    GL11.glNormal3f(data[i + 5], data[i + 6], data[i + 7]);
                    GL11.glTexCoord2f(data[i + 3], data[i + 4]);
                    GL11.glVertex3f(data[i], data[i + 1], data[i + 2]);
                }
            } finally {
                GL11.glEnd();
            }
        }
    }

    /** Ghost-only, lazily registered against the same mapped members as Vape wrappers. */
    private static final class Access extends Mapping {
        final MappingMethod alive, livingAnimations, rotationAngles, visibility;
        final MappingField smallArms, swing, riding, child, sneaking;
        final MappingField body, cubes, children, hidden, shown;
        final MappingField[] transforms;
        final Map<Class<?>, Geometry> geometry = new IdentityHashMap<Class<?>, Geometry>();
        final Constructor<?> playerRenderer;

        Access() throws Exception {
            super(MappedClasses.M);
            alive = method(MappedClasses.zc, "isEntityAlive", Boolean.TYPE);
            livingAnimations = method(MappedClasses.M, "setLivingAnimations", Void.TYPE,
                    MappedClasses.zm, Float.TYPE, Float.TYPE, Float.TYPE);
            rotationAngles = method(MappedClasses.M, "setRotationAngles", Void.TYPE,
                    Float.TYPE, Float.TYPE, Float.TYPE, Float.TYPE, Float.TYPE, Float.TYPE, MappedClasses.zc);
            visibility = method(MappedClasses.D0, "setModelVisibilities", Void.TYPE, MappedClasses.zt);
            smallArms = field(MappedClasses.ud, "smallArms", Boolean.TYPE);
            swing = field(MappedClasses.M, "swingProgress", Float.TYPE);
            riding = field(MappedClasses.M, "isRiding", Boolean.TYPE);
            child = field(MappedClasses.M, "isChild", Boolean.TYPE);
            sneaking = field(MappedClasses.zV, "isSneak", Boolean.TYPE);
            body = field(MappedClasses.zV, "bipedBody", MappedClasses.Yd);
            cubes = field(MappedClasses.Yd, "cubeList", List.class);
            children = field(MappedClasses.Yd, "childModels", List.class);
            hidden = field(MappedClasses.Yd, "isHidden", Boolean.TYPE);
            shown = field(MappedClasses.Yd, "showModel", Boolean.TYPE);
            String[] names = {"offsetX", "offsetY", "offsetZ", "rotationPointX", "rotationPointY",
                    "rotationPointZ", "rotateAngleX", "rotateAngleY", "rotateAngleZ"};
            transforms = new MappingField[names.length];
            for (int i = 0; i < names.length; ++i) transforms[i] = field(MappedClasses.Yd, names[i], Float.TYPE);
            Constructor<?> found = null;
            Object manager = RenderManager.getInstance().getObject();
            for (Constructor<?> candidate : MappedClasses.D0.getDeclaredConstructors()) {
                Class<?>[] types = candidate.getParameterTypes();
                if (types.length == 2 && types[0].isInstance(manager) && types[1] == Boolean.TYPE) {
                    found = candidate;
                    break;
                }
            }
            if (found == null) throw new NoSuchMethodException("Ghost Echo RenderPlayer(RenderManager, boolean)");
            found.setAccessible(true);
            playerRenderer = found;
        }

        private MappingField field(Class<?> owner, String name, Class<?> type) {
            return new MappingField(this, owner, name, true, false, false, type, 0)
                    .register().resolveReflectedField();
        }

        private MappingMethod method(Class<?> owner, String name, Class<?> result, Class<?>... types) {
            return new MappingMethod(this, owner, name, true, false, false, result, types).register();
        }

        Echo capture(EntityPlayerSP me, LarpGfx.V3 position, double born, double life) throws Exception {
            RenderManager manager = RenderManager.getInstance();
            RenderPlayer source = new RenderPlayer(manager.getEntityRenderObject(me).getObject());
            boolean slim = smallArms.getBoolean(source.getMainModel().getObject());
            Object renderer = playerRenderer.newInstance(manager.getObject(), slim);
            visibility.invokeVoid(renderer, me.getObject());
            PlayerModel model = new RenderPlayer(renderer).getMainModel();
            Object handle = model.getObject();
            swing.setFloat(handle, me.L(1f));
            // The local 1.8.9 player is always an adult. The mounted pose is native model state.
            riding.setBoolean(handle, me.S$src$Lgg_vape_wrapper_impl_Entity_$dgzs12().isNotNull());
            child.setBoolean(handle, false);
            float amount = Math.min(1f, me.H$src$F$14vf2tc());
            float limb = me.U$src$F$152kej1();
            float bodyYaw = me.getRenderYawOffset();
            float headYaw = wrap(me.getRotationYawHead() - bodyYaw);
            livingAnimations.invokeVoid(handle, me.getObject(), limb, amount, 1f);
            rotationAngles.invokeVoid(handle, limb, amount, me.l() + 1f,
                    headYaw, me.getRotationPitch(), 1f / 16f, me.getObject());
            Matrix root = new Matrix().rotateY(Math.toRadians(180 - bodyYaw)).scale(-.9375, -.9375, .9375)
                    .translate(0, -1.5078125, 0);
            // RenderPlayer's crouched translation is independent of the limb's crouching pivots.
            if (me.isSneaking()) root = new Matrix().translate(0, -.125, 0).multiply(root);
            List<Float> vertices = new ArrayList<Float>();
            Object[] parts = {model.Z().getObject(), body.getObject(handle), model.getBipedRightArm().getObject(),
                    model.getBipedLeftArm().getObject(), model.getBipedRightLeg().getObject(),
                    model.getBipedLeftLeg().getObject(), model.F().getObject(), model.u().getObject(),
                    model.l().getObject(), model.m$src$Lgg_vape_wrapper_impl_ModelRenderer_$1hr0p8w().getObject(),
                    model.s().getObject(), model.e().getObject()};
            for (Object part : parts) appendPart(part, root, vertices, new IdentityHashMap<Object, Boolean>());
            if (vertices.isEmpty()) return null;
            ResourceLocation skin = me.O();
            TextureObject texture = Minecraft.getTextureManager().getTexture(skin);
            if (texture == null || texture.isNull()) {
                // Load through TextureManager once, restoring its GL cache as well as the actual binding.
                int active = GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE);
                int binding = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
                try {
                    Minecraft.getTextureManager().bindTexture(skin);
                    texture = Minecraft.getTextureManager().getTexture(skin);
                } finally {
                    gg.vape.wrapper.impl.GlStateManager.bindTexture(binding);
                    GL13.glActiveTexture(active);
                }
            }
            if (texture == null || texture.isNull()) throw new IllegalStateException("Ghost Echo skin unavailable");
            List<Mesh> meshes = new ArrayList<Mesh>();
            meshes.add(new Mesh(texture.getId(), vertices, 0xFFFFFFFF));
            return new Echo(position, born, life, meshes);
        }

        private void appendPart(Object part, Matrix parent, List<Float> out,
                                IdentityHashMap<Object, Boolean> path) throws Exception {
            if (part == null || path.put(part, Boolean.TRUE) != null) return;
            try {
                if (hidden.getBoolean(part) || !shown.getBoolean(part)) return;
                double[] f = new double[9];
                for (int i = 0; i < f.length; ++i) f[i] = transforms[i].getFloat(part);
                Matrix matrix = parent.translate(f[0], f[1], f[2]).translate(f[3] / 16, f[4] / 16, f[5] / 16)
                        .rotateZ(f[8]).rotateY(f[7]).rotateX(f[6]);
                Object list = cubes.getObject(part);
                if (list instanceof List<?>) for (Object box : (List<?>) list) {
                    Geometry g = geometry.get(box.getClass());
                    if (g == null) {
                        g = new Geometry(box);
                        geometry.put(box.getClass(), g);
                    }
                    g.append(box, matrix, out);
                }
                Object nested = children.getObject(part);
                if (nested instanceof List<?>) for (Object next : (List<?>) nested) appendPart(next, matrix, out, path);
            } finally {
                path.remove(part);
            }
        }
    }

    /** Resolve real quad/vertex arrays structurally, never substitute a synthetic body. */
    private static final class Geometry {
        final Field quads, vertices, vector, u, v, x, y, z;
        Geometry(Object box) throws Exception {
            quads = quadArrayField(box.getClass());
            Object q = first(quads.get(box));
            vertices = arrayField(q.getClass());
            Object vertex = first(vertices.get(q));
            u = named(vertex.getClass(), Float.TYPE, "texturePositionX", "field_78241_b", "b");
            v = named(vertex.getClass(), Float.TYPE, "texturePositionY", "field_78242_c", "c");
            vector = typed(vertex.getClass(), MappedClasses.qP);
            Object point = vector.get(vertex);
            x = named(point.getClass(), Double.TYPE, "xCoord", "field_72450_a", "a");
            y = named(point.getClass(), Double.TYPE, "yCoord", "field_72448_b", "b");
            z = named(point.getClass(), Double.TYPE, "zCoord", "field_72449_c", "c");
        }
        void append(Object box, Matrix matrix, List<Float> out) throws Exception {
            Object array = quads.get(box);
            for (int i = 0; i < Array.getLength(array); ++i) {
                Object quad = Array.get(array, i);
                if (quad == null) continue;
                Object points = vertices.get(quad);
                if (Array.getLength(points) != 4) throw new IllegalStateException("Ghost Echo requires native quads");
                double[][] p = new double[4][];
                float[][] uv = new float[4][2];
                for (int j = 0; j < 4; ++j) {
                    Object vertex = Array.get(points, j), point = vector.get(vertex);
                    p[j] = matrix.point(x.getDouble(point) / 16, y.getDouble(point) / 16, z.getDouble(point) / 16);
                    uv[j][0] = u.getFloat(vertex);
                    uv[j][1] = v.getFloat(vertex);
                }
                double ax = p[1][0] - p[0][0], ay = p[1][1] - p[0][1], az = p[1][2] - p[0][2];
                double bx = p[2][0] - p[0][0], by = p[2][1] - p[0][1], bz = p[2][2] - p[0][2];
                double nx = ay * bz - az * by, ny = az * bx - ax * bz, nz = ax * by - ay * bx;
                double length = Math.sqrt(nx * nx + ny * ny + nz * nz);
                if (length < 1.0E-12) continue;
                for (int j = 0; j < 4; ++j) {
                    for (double coordinate : p[j]) out.add((float) coordinate);
                    out.add(uv[j][0]); out.add(uv[j][1]);
                    out.add((float) (nx / length)); out.add((float) (ny / length)); out.add((float) (nz / length));
                }
            }
        }
    }

    private static Object first(Object array) {
        if (array == null || Array.getLength(array) == 0) throw new IllegalStateException("Ghost Echo empty native geometry");
        return Array.get(array, 0);
    }

    private static Field quadArrayField(Class<?> type) throws Exception {
        Field result = null;
        for (Field field : type.getDeclaredFields()) {
            Class<?> array = field.getType();
            if (Modifier.isStatic(field.getModifiers()) || !array.isArray()
                    || array.getComponentType().isPrimitive()) continue;
            // ModelBox also has PositionTextureVertex[]. Only TexturedQuad owns a vertex array.
            boolean quad = false;
            for (Field nested : array.getComponentType().getDeclaredFields()) {
                if (!Modifier.isStatic(nested.getModifiers()) && nested.getType().isArray()
                        && !nested.getType().getComponentType().isPrimitive()) quad = true;
            }
            if (!quad) continue;
            if (result != null) throw new NoSuchFieldException("Ambiguous Ghost Echo face array: " + type.getName());
            result = field;
        }
        if (result == null) throw new NoSuchFieldException("Ghost Echo face array: " + type.getName());
        result.setAccessible(true);
        return result;
    }

    private static Field arrayField(Class<?> type) throws Exception {
        Field result = null;
        for (Field field : type.getDeclaredFields()) {
            if (!Modifier.isStatic(field.getModifiers()) && field.getType().isArray()
                    && !field.getType().getComponentType().isPrimitive()) {
                if (result != null) throw new NoSuchFieldException("Ambiguous Ghost Echo quad array: " + type.getName());
                result = field;
            }
        }
        if (result == null) throw new NoSuchFieldException("Ghost Echo quad array: " + type.getName());
        result.setAccessible(true);
        return result;
    }

    private static Field typed(Class<?> type, Class<?> fieldType) throws Exception {
        for (Field field : type.getDeclaredFields()) {
            if (!Modifier.isStatic(field.getModifiers()) && field.getType() == fieldType) {
                field.setAccessible(true);
                return field;
            }
        }
        throw new NoSuchFieldException("Ghost Echo vertex vector: " + type.getName());
    }

    private static Field named(Class<?> type, Class<?> fieldType, String... names) throws Exception {
        for (String name : names) {
            try {
                Field field = type.getDeclaredField(name);
                if (field.getType() == fieldType && !Modifier.isStatic(field.getModifiers())) {
                    field.setAccessible(true);
                    return field;
                }
            } catch (NoSuchFieldException ignored) { }
        }
        throw new NoSuchFieldException("Ghost Echo vertex field: " + type.getName() + "." + names[0]);
    }

    private static float wrap(float angle) {
        angle %= 360;
        if (angle >= 180) angle -= 360;
        if (angle < -180) angle += 360;
        return angle;
    }

    /** Column-major affine matrices matching vanilla's translate / Z,Y,X rotation order. */
    private static final class Matrix {
        final double[] m;
        Matrix() {
            m = new double[16];
            m[0] = m[5] = m[10] = m[15] = 1;
        }
        Matrix(double[] values) { m = values; }
        Matrix multiply(Matrix other) {
            double[] r = new double[16];
            for (int c = 0; c < 4; ++c) for (int row = 0; row < 4; ++row)
                for (int k = 0; k < 4; ++k) r[c * 4 + row] += m[k * 4 + row] * other.m[c * 4 + k];
            return new Matrix(r);
        }
        Matrix translate(double x, double y, double z) {
            Matrix n = new Matrix(); n.m[12] = x; n.m[13] = y; n.m[14] = z; return multiply(n);
        }
        Matrix scale(double x, double y, double z) {
            Matrix n = new Matrix(); n.m[0] = x; n.m[5] = y; n.m[10] = z; return multiply(n);
        }
        Matrix rotateX(double a) {
            Matrix n = new Matrix(); double c = Math.cos(a), s = Math.sin(a);
            n.m[5] = c; n.m[6] = s; n.m[9] = -s; n.m[10] = c; return multiply(n);
        }
        Matrix rotateY(double a) {
            Matrix n = new Matrix(); double c = Math.cos(a), s = Math.sin(a);
            n.m[0] = c; n.m[2] = -s; n.m[8] = s; n.m[10] = c; return multiply(n);
        }
        Matrix rotateZ(double a) {
            Matrix n = new Matrix(); double c = Math.cos(a), s = Math.sin(a);
            n.m[0] = c; n.m[1] = s; n.m[4] = -s; n.m[5] = c; return multiply(n);
        }
        double[] point(double x, double y, double z) {
            return new double[]{m[0] * x + m[4] * y + m[8] * z + m[12],
                    m[1] * x + m[5] * y + m[9] * z + m[13],
                    m[2] * x + m[6] * y + m[10] * z + m[14]};
        }
    }
}

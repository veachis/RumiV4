package gg.vape.module.render;

import gg.vape.Vape;
import gg.vape.mapping.MappedClasses;
import gg.vape.wrapper.impl.GlStateManager;
import gg.vape.wrapper.impl.Minecraft;
import gg.vape.wrapper.impl.RenderLivingBase;
import gg.vape.wrapper.impl.ResourceLocation;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;

/** Wings-only adapter for the game's textured dragon wing and wing tip. */
final class WingsDragonModel {
    private final Object wing;
    private final Object tip;
    private final Field angleX;
    private final Field angleY;
    private final Field angleZ;
    private final Method render;
    private final ResourceLocation texture;

    private WingsDragonModel(Object model) throws ReflectiveOperationException {
        this.wing = field(model.getClass(), "wing", "field_78225_k", "k").get(model);
        this.tip = field(model.getClass(), "wingTip", "field_78222_l", "l").get(model);
        Class<?> partClass = MappedClasses.Yd;
        this.angleX = field(partClass, "rotateAngleX", "field_78795_f", "f");
        this.angleY = field(partClass, "rotateAngleY", "field_78796_g", "g");
        this.angleZ = field(partClass, "rotateAngleZ", "field_78808_h", "h");
        field(partClass, "rotationPointX", "field_78800_c", "c").setFloat(this.wing, 0.0f);
        field(partClass, "rotationPointY", "field_78797_d", "d").setFloat(this.wing, 0.0f);
        field(partClass, "rotationPointZ", "field_78798_e", "e").setFloat(this.wing, 0.0f);
        this.render = renderMethod(partClass);
        this.texture = ResourceLocation.create("textures/entity/enderdragon/dragon.png");
    }

    static WingsDragonModel create() throws ReflectiveOperationException {
        Object manager = Minecraft.D().getObject();
        Method lookup = null;
        for (Class<?> type = manager.getClass(); type != null && lookup == null; type = type.getSuperclass()) {
            for (Method method : type.getDeclaredMethods()) {
                Class<?>[] args = method.getParameterTypes();
                if (!Modifier.isStatic(method.getModifiers()) && args.length == 1 && args[0] == Class.class
                        && MappedClasses.VQ.isAssignableFrom(method.getReturnType())) {
                    if (lookup != null) throw new NoSuchMethodException("Ambiguous dragon renderer lookup");
                    lookup = method;
                }
            }
        }
        if (lookup == null) throw new NoSuchMethodException("getEntityClassRenderObject");
        lookup.setAccessible(true);
        Object renderer = lookup.invoke(manager, MappedClasses.Z8);
        if (renderer == null) throw new IllegalStateException("Dragon renderer unavailable");
        Object liveModel = new RenderLivingBase(renderer).getMainModel().getObject();
        if (liveModel == null) throw new IllegalStateException("Dragon model unavailable");
        // Own every part: setting wing angles must never alter the renderer's live model.
        Constructor<?> constructor = liveModel.getClass().getDeclaredConstructor(float.class);
        constructor.setAccessible(true);
        return new WingsDragonModel(constructor.newInstance(0.0f));
    }

    void draw(float userSize, int argb, float wingX, float wingY, float wingZ, float tipZ)
            throws ReflectiveOperationException {
        int activeTexture = GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE);
        GlStateManager.setActiveTexture(GL13.GL_TEXTURE0);
        int previousTexture = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        try {
            Minecraft.getTextureManager().bindTexture(this.texture);
            GL11.glEnable(GL11.GL_TEXTURE_2D);
            GL11.glEnable(GL11.GL_ALPHA_TEST);
            GL11.glAlphaFunc(GL11.GL_GREATER, 0.0f);
            GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
            GL11.glColor4f((argb >>> 16 & 255) / 255.0f, (argb >>> 8 & 255) / 255.0f,
                    (argb & 255) / 255.0f, (argb >>> 24) / 255.0f);
            for (int side = -1; side <= 1; side += 2) {
                GL11.glPushMatrix();
                try {
                    // The 1.8.9 vanilla model stores one side; its renderer mirrors it for the other.
                    GL11.glTranslatef(side * 2.25f / 16.0f, 3.4f / 16.0f,
                            (2.1f + 4.0f * (float) Math.sqrt(2.0) * 0.15f * userSize) / 16.0f);
                    float scale = 0.15f * userSize;
                    GL11.glScalef(side > 0 ? -scale : scale, scale, scale);
                    this.angleX.setFloat(this.wing, wingX);
                    this.angleY.setFloat(this.wing, wingY);
                    this.angleZ.setFloat(this.wing, wingZ);
                    this.angleX.setFloat(this.tip, 0.0f);
                    this.angleY.setFloat(this.tip, 0.0f);
                    this.angleZ.setFloat(this.tip, tipZ);
                    this.render.invoke(this.wing, 1.0f / 16.0f);
                } finally {
                    GL11.glPopMatrix();
                }
            }
        } finally {
            // Restore both the binding and Minecraft's cached texture state before popAttrib.
            GlStateManager.bindTexture(previousTexture);
            GlStateManager.setActiveTexture(activeTexture);
        }
    }

    private static Method renderMethod(Class<?> type) throws NoSuchMethodException {
        for (String name : new String[]{"render", "func_78785_a", "a"}) {
            try {
                Method method = type.getDeclaredMethod(name, float.class);
                method.setAccessible(true);
                return method;
            } catch (NoSuchMethodException ignored) {
                // Try the other verified 1.8.9 member name.
            }
        }
        throw new NoSuchMethodException("ModelRenderer.render(float)");
    }

    private static Field field(Class<?> type, String... names) throws NoSuchFieldException {
        for (String name : names) {
            try {
                Field field = type.getDeclaredField(name);
                field.setAccessible(true);
                return field;
            } catch (NoSuchFieldException ignored) {
                // Keep the fallback local to these Wings model fields.
            }
        }
        throw new NoSuchFieldException(type.getName() + "." + names[0]);
    }
}

package gg.vape.wrapper.impl;

import gg.vape.Vape;
import gg.vape.mapping.mappings.MItemRenderer;
import gg.vape.mapping.mappings.MRenderManager;
import gg.vape.utils.MathUtil;
import gg.vape.wrapper.Wrapper;
import org.lwjgl.opengl.GL11;

import java.lang.reflect.Method;

public class ItemRenderer extends Wrapper {
    private static Method cachedRenderPlayerArm = null;
    private static boolean searchedRenderPlayerArm = false;

    public void g(EntityLivingBase entityLivingBase, ItemStack itemStack, ItemRendererBridge itemRendererBridge) {
        ItemRenderer.vapeInstance.getMappingsMapperCompat().qE.Z(this.I, entityLivingBase.getObject(), itemStack.getObject(), itemRendererBridge.getObject());
    }

    public ItemRenderer(Object object) {
        super(object);
    }

    public void X(AbstractClientPlayer abstractClientPlayer) {
        MItemRenderer.K(ItemRenderer.vapeInstance.getMappingsMapperCompat().qE, this.I, abstractClientPlayer.getObject());
    }

    public float e() {
        return ItemRenderer.vapeInstance.getMappingsMapperCompat().qE.S(this.I);
    }

    public ItemStack k() {
        return new ItemStack(ItemRenderer.vapeInstance.getMappingsMapperCompat().qE.v(this.I));
    }

    public float R() {
        return ItemRenderer.vapeInstance.getMappingsMapperCompat().qE.Y(this.I);
    }

    public void renderPlayerArm(EntityPlayerSP player, float equipProgress, float swingProgress) {
        if (this.I == null || player == null || player.getObject() == null) {
            return;
        }

        if (!searchedRenderPlayerArm || cachedRenderPlayerArm == null) {
            searchedRenderPlayerArm = true;
            Class<?> curr = this.I.getClass();
            while (curr != null && curr != Object.class) {
                for (Method m : curr.getDeclaredMethods()) {
                    if (m.getParameterCount() == 3) {
                        Class<?>[] p = m.getParameterTypes();
                        if (p[1] == Float.TYPE && p[2] == Float.TYPE && !p[0].isPrimitive()) {
                            m.setAccessible(true);
                            cachedRenderPlayerArm = m;
                            break;
                        }
                    }
                }
                if (cachedRenderPlayerArm != null) break;
                curr = curr.getSuperclass();
            }
        }

        if (cachedRenderPlayerArm != null) {
            try {
                cachedRenderPlayerArm.invoke(this.I, player.getObject(), equipProgress, swingProgress);
                return;
            } catch (Throwable ignored) {}
        }

        renderArmDirect(player, equipProgress, swingProgress);
    }

    public static void renderArmDirect(EntityPlayerSP player, float equipProgress, float swingProgress) {
        try {
            GL11.glPushMatrix();
            float f = -0.3F * MathUtil.sin(MathUtil.sqrt(swingProgress) * (float)Math.PI);
            float f1 = 0.4F * MathUtil.sin(MathUtil.sqrt(swingProgress) * (float)Math.PI * 2.0F);
            float f2 = -0.4F * MathUtil.sin(swingProgress * (float)Math.PI);
            GL11.glTranslatef(f, f1, f2);
            GL11.glTranslatef(0.64F, -0.6F + equipProgress * -0.6F, -0.72F);
            GlStateManager.d(45.0F, 0.0F, 1.0F, 0.0F);
            float f3 = MathUtil.sin(swingProgress * swingProgress * (float)Math.PI);
            float f4 = MathUtil.sin(MathUtil.sqrt(swingProgress) * (float)Math.PI);
            GlStateManager.d(f4 * 70.0F, 0.0F, 1.0F, 0.0F);
            GlStateManager.d(f3 * -20.0F, 0.0F, 0.0F, 1.0F);

            Minecraft.getTextureManager().bindTexture(player.O());
            GL11.glTranslatef(-1.0F, 3.6F, 3.5F);
            GlStateManager.d(120.0F, 0.0F, 0.0F, 1.0F);
            GlStateManager.d(200.0F, 1.0F, 0.0F, 0.0F);
            GlStateManager.d(-135.0F, 0.0F, 1.0F, 0.0F);
            GL11.glTranslatef(5.6F, 0.0F, 0.0F);

            RenderManager rm = Minecraft.D();
            if (rm != null && rm.getObject() != null) {
                Object rpObj = MRenderManager.O(Vape.INSTANCE.getMappings().CA, rm.getObject(), player.getObject());
                if (rpObj != null) {
                    RenderPlayer rp = new RenderPlayer(rpObj);
                    GL11.glDisable(GL11.GL_CULL_FACE);
                    rp.renderRightArm(player);
                    GL11.glEnable(GL11.GL_CULL_FACE);
                }
            }
            GL11.glPopMatrix();
        } catch (Throwable ignored) {}
    }
}

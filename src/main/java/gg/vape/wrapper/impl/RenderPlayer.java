package gg.vape.wrapper.impl;

import java.lang.reflect.Method;

public class RenderPlayer
extends RenderLivingBase<EntityPlayer> {
    private static Method cachedRenderRightArm = null;
    private static boolean searchedRightArm = false;

    public RenderPlayer(Object renderPlayerHandle) {
        super(renderPlayerHandle);
    }

    public ModelBiped getModelBipedMain() {
        return new ModelBiped(RenderPlayer.vapeInstance.getMappingsMapperCompat().renderPlayer.getMainModel(this.I));
    }

    @Override
    public PlayerModel getMainModel() {
        return new PlayerModel(RenderPlayer.vapeInstance.getMappingsMapperCompat().renderPlayer.getMainModel(this.I));
    }

    public void renderRightArm(AbstractClientPlayer player) {
        if (this.I == null || player == null || player.getObject() == null) {
            return;
        }

        if (!searchedRightArm || cachedRenderRightArm == null) {
            searchedRightArm = true;
            Class<?> targetCls = player.getObject().getClass();
            Class<?> curr = this.I.getClass();
            while (curr != null && curr != Object.class) {
                for (Method m : curr.getDeclaredMethods()) {
                    if (m.getParameterCount() == 1 && m.getReturnType() == Void.TYPE) {
                        Class<?> p = m.getParameterTypes()[0];
                        if (p.isAssignableFrom(targetCls) || p.getSimpleName().contains("Player") || !p.isPrimitive()) {
                            String name = m.getName();
                            String lower = name.toLowerCase();
                            if (lower.equals("renderrightarm") || lower.equals("func_177138_b") || name.equals("b") || lower.contains("rightarm") || (lower.contains("right") && !lower.contains("left"))) {
                                m.setAccessible(true);
                                cachedRenderRightArm = m;
                                break;
                            }
                        }
                    }
                }
                if (cachedRenderRightArm != null) break;
                curr = curr.getSuperclass();
            }

            if (cachedRenderRightArm == null) {
                curr = this.I.getClass();
                while (curr != null && curr != Object.class) {
                    for (Method m : curr.getDeclaredMethods()) {
                        if (m.getParameterCount() == 1 && m.getReturnType() == Void.TYPE) {
                            Class<?> p = m.getParameterTypes()[0];
                            if (p.isAssignableFrom(targetCls) || p.getSimpleName().contains("Player")) {
                                String name = m.getName();
                                if (name.length() <= 2 || name.toLowerCase().contains("arm")) {
                                    m.setAccessible(true);
                                    cachedRenderRightArm = m;
                                    break;
                                }
                            }
                        }
                    }
                    if (cachedRenderRightArm != null) break;
                    curr = curr.getSuperclass();
                }
            }
        }

        if (cachedRenderRightArm != null) {
            try {
                cachedRenderRightArm.invoke(this.I, player.getObject());
            } catch (Throwable ignored) {}
        }
    }
}

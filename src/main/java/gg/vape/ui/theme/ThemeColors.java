package gg.vape.ui.theme;

import gg.vape.Vape;
import gg.vape.module.none.ClientSettings;
import gg.vape.unmap.ColorUtil;
import java.awt.Color;

public class ThemeColors {
    public final Color s;
    public final Color Y;
    public final Color r;
    public final Color i;
    public final Color f;
    public final Color M;
    public final Color U;
    public final Color A;
    public static final ThemeColors J = new ThemeColors();
    public final Color I;
    public final Color Q;
    public final Color V;
    public final Color u;
    public final Color N;
    public final Color Z;
    public final Color q;
    public final Color c;
    public final Color h;
    public final Color W;
    public final Color C;
    private static int j;
    public final Color l;
    private Color G;
    public final Color K;
    public final Color m;
    public final Color H;
    public final Color S;
    public final Color g;
    public final Color o;
    public final Color d;
    public final Color X;
    public final Color a;
    public final Color R;
    public final Color O;
    public final Color k;
    public final Color T;
    public final Color E;
    public final Color y;
    public final Color B = new Color(240, 240, 240);
    public final Color t;
    public final Color F;
    private Color x;
    public final Color z;

    public ThemeColors() {
        this.O = new Color(255, 255, 255);
        this.d = new Color(250, 50, 56);
        this.c = new Color(255, 89, 94);
        this.T = new Color(220, 220, 220);
        this.X = new Color(245, 245, 245);
        this.I = new Color(200, 200, 200);
        this.N = new Color(200, 200, 200, 51);
        this.Y = new Color(235, 235, 235);
        this.V = new Color(210, 210, 210);
        this.W = new Color(128, 128, 128);
        this.f = new Color(245, 245, 245);
        this.K = new Color(42, 42, 42);
        this.U = new Color(240, 240, 240);
        this.r = new Color(8, 8, 8);
        this.i = new Color(12, 12, 12);
        this.H = new Color(22, 22, 22);
        this.S = new Color(22, 22, 22);
        this.m = new Color(16, 16, 16);
        this.l = new Color(42, 42, 42, 128);
        this.F = new Color(32, 32, 32);
        this.R = new Color(20, 20, 20);
        this.a = new Color(26, 26, 26);
        this.o = new Color(36, 36, 36);
        this.y = new Color(42, 42, 42);
        this.k = new Color(255, 255, 255, 12);
        this.A = new Color(245, 245, 245);
        this.Z = new Color(170, 170, 170);
        this.h = new Color(72, 72, 72);
        this.s = new Color(255, 255, 255, 26);
        this.Q = new Color(30, 30, 30);
        this.C = new Color(115, 115, 115);
        this.g = new Color(28, 28, 28, 255);
        this.t = new Color(0, 0, 0, 0);
        this.E = new Color(255, 255, 255, 10);
        this.z = new Color(255, 255, 255, 16);
        this.M = new Color(255, 255, 255, 24);
        this.q = new Color(220, 220, 220);
        this.u = new Color(0, 0, 0, 175);
        this.x = Color.WHITE;
        this.G = Color.BLACK;
    }


    public static int U() {
        int n = ThemeColors.W();
        return 15;
    }

    public Color z() {
        return ClientSettings.INSTANCE.getAccentColor();
    }

    static {
        ThemeColors.l(0);
    }

    public Color B() {
        if (Vape.INSTANCE.getClientSettings().guiColor.isRainbowEnabled()) {
            return new Color(45, 45, 45);
        }
        if (this.z().equals(this.x)) {
            return this.G;
        }
        this.x = this.z();
        this.G = ColorUtil.getContrastingGray(this.x, 45, 240);
        return this.G;
    }

    public static int W() {
        return j;
    }

    public static void l(int n) {
        j = n;
    }
}


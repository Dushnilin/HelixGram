package tw.nekomimi.nekogram.ui.icons;

import android.annotation.SuppressLint;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.graphics.drawable.Drawable;
import android.util.DisplayMetrics;

import androidx.annotation.Nullable;

import xyz.nextalone.nagram.NaConfig;

@SuppressLint("UseCompatLoadingForDrawables")
public class IconsResources extends Resources {

    public static final int ICON_REPLACE_SOLAR = 1;
    private final Resources base;
    private int _iconsType = -1;
    private float lastDensity;
    private float lastScaledDensity;
    private int lastDensityDpi;
    private int lastWidthPixels;
    private int lastHeightPixels;
    private float lastFontScale;
    private int lastConfigDensityDpi;
    private int lastOrientation;
    private int lastScreenWidthDp;
    private int lastScreenHeightDp;
    private int lastSmallestScreenWidthDp;
    private int lastUiMode;
    private int lastScreenLayout;

    @SuppressWarnings("deprecation")
    public IconsResources(Resources resources) {
        super(resources.getAssets(), resources.getDisplayMetrics(), resources.getConfiguration());
        this.base = resources;
        recordMetricsAndConfig(resources.getDisplayMetrics(), resources.getConfiguration());
    }

    public boolean isWrapping(Resources resources) {
        return this.base == resources;
    }

    @SuppressWarnings("deprecation")
    public void syncWith(Resources baseResources) {
        if (baseResources == null) {
            return;
        }
        DisplayMetrics dm = baseResources.getDisplayMetrics();
        Configuration cfg = baseResources.getConfiguration();
        if (dm == null || cfg == null) {
            return;
        }
        boolean changed =
                Math.abs(dm.density - lastDensity) > 0.0001f ||
                Math.abs(dm.scaledDensity - lastScaledDensity) > 0.0001f ||
                dm.densityDpi != lastDensityDpi ||
                dm.widthPixels != lastWidthPixels ||
                dm.heightPixels != lastHeightPixels ||
                Math.abs(cfg.fontScale - lastFontScale) > 0.0001f ||
                cfg.densityDpi != lastConfigDensityDpi ||
                cfg.orientation != lastOrientation ||
                cfg.screenWidthDp != lastScreenWidthDp ||
                cfg.screenHeightDp != lastScreenHeightDp ||
                cfg.smallestScreenWidthDp != lastSmallestScreenWidthDp ||
                cfg.uiMode != lastUiMode ||
                cfg.screenLayout != lastScreenLayout;
        if (changed) {
            super.updateConfiguration(cfg, dm);
            recordMetricsAndConfig(dm, cfg);
        }
    }

    private void recordMetricsAndConfig(DisplayMetrics dm, Configuration cfg) {
        if (dm != null) {
            lastDensity = dm.density;
            lastScaledDensity = dm.scaledDensity;
            lastDensityDpi = dm.densityDpi;
            lastWidthPixels = dm.widthPixels;
            lastHeightPixels = dm.heightPixels;
        }
        if (cfg != null) {
            lastFontScale = cfg.fontScale;
            lastConfigDensityDpi = cfg.densityDpi;
            lastOrientation = cfg.orientation;
            lastScreenWidthDp = cfg.screenWidthDp;
            lastScreenHeightDp = cfg.screenHeightDp;
            lastSmallestScreenWidthDp = cfg.smallestScreenWidthDp;
            lastUiMode = cfg.uiMode;
            lastScreenLayout = cfg.screenLayout;
        }
    }

    @Override
    public DisplayMetrics getDisplayMetrics() {
        return base != null ? base.getDisplayMetrics() : super.getDisplayMetrics();
    }

    @Override
    public Configuration getConfiguration() {
        return base != null ? base.getConfiguration() : super.getConfiguration();
    }

    @Override
    public Drawable getDrawable(int id) throws NotFoundException {
        syncWith(base);
        return super.getDrawable(getConversion(id), null);
    }

    @Override
    public Drawable getDrawable(int id, @Nullable Theme theme) throws NotFoundException {
        syncWith(base);
        return super.getDrawable(getConversion(id), theme);
    }

    @Nullable
    @Override
    public Drawable getDrawableForDensity(int id, int density, @Nullable Theme theme) {
        syncWith(base);
        return super.getDrawableForDensity(getConversion(id), density, theme);
    }

    @Nullable
    @Override
    public Drawable getDrawableForDensity(int id, int density) throws NotFoundException {
        syncWith(base);
        return super.getDrawableForDensity(getConversion(id), density, null);
    }

    private int getConversion(int icon) {
        return getConversion(icon, -1);
    }

    private int getConversion(int icon, int forcedIconsType) {
        if (_iconsType == -1) {
            _iconsType = NaConfig.INSTANCE.getIconReplacements().Int();
        }

        int consideredIconsType = forcedIconsType == -1 ? _iconsType : forcedIconsType;

        if (consideredIconsType == ICON_REPLACE_SOLAR) {
            return SolarIcons.Companion.getConversion(icon);
        }

        return icon;
    }
}

"""Title-specific Vulkan replay optimizations for nx2android 0.5.0."""
from mali_present import patch


def configure_renderer(engine):
    android = engine / "android"
    # Presented timestamps arrive eight frames later. Keep the actual Android
    # target beside each submission so that a normal 30 FPS frame isn't counted
    # as a miss against the title's 60 Hz simulation. Leave simulation alone.
    patch(engine / "gfx/nvn/hle_nvn.c", [
        ("static uint8_t g_hold_ring[16];", """static uint8_t g_hold_ring[16];
static double diva_period_ms[16];"""),
        ("    g_hold_ring[o->presents % 16] = (uint8_t)present_itv(o);",
         """    g_hold_ring[o->presents % 16] = (uint8_t)present_itv(o);
    diva_period_ms[o->presents % 16] = period / 1000000.0;"""),
        ("    return held > tgt ? held : tgt;", """    double earlier = diva_period_ms[(n - 1) % 16], current = diva_period_ms[n % 16];
    if (earlier > held) held = earlier;
    if (current > held) held = current;
    return held > tgt ? held : tgt;"""),
        ("    { unsigned n = g_tn[0] < TWIN ? g_tn[0] : TWIN, over = 0;",
         """    if (g_pres_exp_last > tgt) tgt = g_pres_exp_last;
    { unsigned n = g_tn[0] < TWIN ? g_tn[0] : TWIN, over = 0;"""),
        ("drop += x > g_pres_exp[i] * 1.5;", """// Allow the same quarter-refresh margin as Android's adaptive controller.
          extern double vk_refresh_ms(void);
          drop += x > g_pres_exp[i] * 1.5 + vk_refresh_ms() * .25;""")
    ])
    # Keep only one prewarm compiler on memory-constrained devices. Multiple
    # concurrent driver compilers raise peak RAM use during a warm startup.
    patch(android / "gfx_vk_exec_pipelines.inc", [
        ("    g_pw_left = g_pw_n; g_pw_t0 = tick();",
         '    if (getenv("DIVAMIX_LOW_MEMORY")) nt = 1;\n    g_pw_left = g_pw_n; g_pw_t0 = tick();')
    ])
    patch(android / "gfx_vk_core.c", [
        ('NULL, dir, dirs, drv, NULL, NULL)',
         'NULL, dir, getenv("DIVAMIX_DRIVER_DIR") ? getenv("DIVAMIX_DRIVER_DIR") : dirs, drv, NULL, NULL)')
    ])
    # On a cold Mali cache missing passes during stage setup can lose lighting.
    # Retain threaded prewarm and wait for genuinely new pipelines on a miss.
    patch(android / "gfx_vk_exec_pipelines.inc", [
        ("if (async_pipe(k)) return VK_NULL_HANDLE;",
         "if (V.props.vendorID != 0x13b5 && async_pipe(k)) return VK_NULL_HANDLE;")
    ])
    # The attachment views and their validated images have already been resolved
    # by begin_pass. The sample-count diagnostics used to look them up again.
    patch(android / "gfx_vk_exec_passes.inc", [
        ("vkimg_t *dim = NULL; if (da.imageView) vk_tex_view(&S.rt_dep, S.rt_has_dview ? &S.rt_dview : NULL, 0xff, 0, 1, &dim);",
         "vkimg_t *dim = da.imageView ? P_att[8].im : NULL;"),
        ("vkimg_t *im2; vk_tex_view(&S.rt_col[i], S.rt_has_cview[i] ? &S.rt_cview[i] : NULL, 0xff, 0, 1, &im2); cs[i]",
         "vkimg_t *im2 = P_att[i].im; cs[i]"),
        ("vkimg_t *im2; vk_tex_view(&S.rt_dep, S.rt_has_dview ? &S.rt_dview : NULL, 0xff, 0, 1, &im2); cs[8]",
         "vkimg_t *im2 = dim; cs[8]"),
    ])

    # Report the largest widescreen depth-backed target once per size increase.
    # This distinguishes actual scene dimensions from display and UI dimensions.
    patch(android / "gfx_vk_exec_passes.inc", [
        ("    S.pass_open = 2; S.pass_w = w; S.pass_h = h;", """    static unsigned diva_scene_height;
    if (dim && ncol && h > diva_scene_height && w*9 >= h*15 && w*9 <= h*17) {
        diva_scene_height=h;
        VKLOG("[DivaMix+] largest scene attachment so far %ux%u",w,h);
    }
    S.pass_open = 2; S.pass_w = w; S.pass_h = h;""")
    ])
    # Android WSI scales a smaller swapchain to the surface during presentation.
    # Preserve the 1280x720 game frame and the window's aspect, including bars.
    # Track the physical window separately for resize and touch hit testing.
    patch(android / "gfx_vk_present.c", [
        ("static int swap_make(void) {", """static int sr_on(void);
static VkExtent2D diva_window;
static int diva_sized, diva_fallback;
static int swap_make(void) {"""),
        ("    if (g_swap && ww > 0 && wh > 0 && ((uint32_t)ww != g_sext.width || (uint32_t)wh != g_sext.height)) swap_destroy();",
         """    static int fit = -1;
    if (fit < 0) {
        const char *opt = getenv("DIVAMIX_PRESENT_720");
        fit = opt && atoi(opt);
    }
    int use720 = fit && !diva_fallback && wh > 720 && ww * 9 >= wh * 16
        && !dm_external_active() && !sr_on();
    if (g_swap && ww > 0 && wh > 0 && (diva_sized != use720 ||
            (uint32_t)ww != diva_window.width || (uint32_t)wh != diva_window.height)) swap_destroy();"""),
        ("    if (!g_sext.width || !g_sext.height) g_sext = caps.currentExtent;",
         """    if (!g_sext.width || !g_sext.height) g_sext = caps.currentExtent;
    diva_window = g_sext;
    diva_sized = use720;
    if (use720) {
        uint32_t width = ((uint32_t)ww * 360 + wh / 2) / wh * 2;
        if (width >= caps.minImageExtent.width && width <= caps.maxImageExtent.width &&
            720 >= caps.minImageExtent.height && 720 <= caps.maxImageExtent.height) {
            g_sext = (VkExtent2D){width,720};
        } else {
            diva_sized = 0;
            diva_fallback = 1;
        }
    }"""),
        ("    VkResult r = vkCreateSwapchainKHR(V.dev, &ci, NULL, &g_swap);",
         """    VkResult r = vkCreateSwapchainKHR(V.dev, &ci, NULL, &g_swap);
    if (diva_sized && r) {
        VKLOG("[DivaMix+] 720p presentation unavailable (%d), retrying at window size", r);
        diva_fallback = 1;
        diva_sized = 0;
        g_sext = diva_window;
        ci.imageExtent = g_next = g_pre == VK_SURFACE_TRANSFORM_IDENTITY_BIT_KHR
            ? g_sext : (VkExtent2D){g_sext.height, g_sext.width};
        r = vkCreateSwapchainKHR(V.dev, &ci, NULL, &g_swap);
    }"""),
    ])

    # SGSR output is independent of the game's internal stage scale. Preserve
    # letterboxing and input coordinates when Android accepts a custom extent.
    patch(android / "gfx_vk_present.c", [
        ("    uint32_t n = caps.minImageCount < 3 ? 3 : caps.minImageCount;", """    int diva_output = 0;
    const char *selected_height = getenv("DIVAMIX_UPSCALE");
    if (selected_height && !diva_fallback && ww>0 && wh>0) {
        int goal = atoi(selected_height);
        if (goal==1080 || goal==1440) {
            uint32_t tw = goal*16/9, th = goal;
            if ((int64_t)ww*9 > (int64_t)wh*16) tw = (uint32_t)(((int64_t)ww*goal/2+wh/2)/wh)*2;
            else th = (uint32_t)(((int64_t)wh*tw/2+ww/2)/ww)*2;
            if (tw>=caps.minImageExtent.width && tw<=caps.maxImageExtent.width &&
                th>=caps.minImageExtent.height && th<=caps.maxImageExtent.height) {
                g_sext=(VkExtent2D){tw,th};
                diva_output=goal;
            } else VKLOG("[DivaMix+] upscale %dp unsupported, using window size", goal);
        }
    }
    uint32_t n = caps.minImageCount < 3 ? 3 : caps.minImageCount;"""),
        ("    if (diva_sized && r) {", """    if (diva_output && r) {
        VKLOG("[DivaMix+] upscale %dp unavailable (%d), using window size",diva_output,r);
        diva_fallback=1;
        g_sext=diva_window;
        ci.imageExtent=g_next=g_pre==VK_SURFACE_TRANSFORM_IDENTITY_BIT_KHR
            ? g_sext : (VkExtent2D){g_sext.height,g_sext.width};
        r=vkCreateSwapchainKHR(V.dev,&ci,NULL,&g_swap);
    } else if (diva_output) VKLOG("[DivaMix+] upscale requested %dp, surface %ux%u",diva_output,g_sext.width,g_sext.height);
    if (diva_sized && r) {"""),
        ("    if (V.has_dtiming && r >= 0) present_time_map(ptm.presentID, ticket);", """    if (V.has_dtiming && r >= 0) present_time_map(ptm.presentID, ticket);
    static int diva_presented;
    if (r >= 0 && !diva_presented) {
        diva_presented=1;
        const char *pending=getenv("DIVAMIX_DRIVER_PENDING");
        if (pending) remove(pending);
    }"""),
    ])

    # A fallback system present must not clear the failed driver marker.
    patch(android / "gfx_vk_core.c", [
        ('        if (!(lib = dlopen("libvulkan.so",', '''        if (drv && *drv && getenv("DIVAMIX_DRIVER_PENDING")) {
            unsetenv("DIVAMIX_DRIVER_PENDING");
            VKLOG("[DivaMix+] Auto driver probe failed, keep System until Auto is reselected");
        }
        if (!(lib = dlopen("libvulkan.so",'''),
    ])

"""Android bindings for the US game settings and pause-menu editor."""
from pathlib import Path
from mali_present import patch

def configure_plugin(engine):
    source = Path(__file__).resolve().parents[1]
    android = engine / "android"
    host = engine / "host"
    (host / "diva_plugin.inc").write_bytes((source / "trial/plugin.inc").read_bytes())
    # A portable rom/ replacement may be requested through a platform subroot.
    # Check the literal path first within each layer, then the portable file.
    patch(host / "hle_fs.c", [
        ("""            strlcpy(out, candidate, n); free(roots); return 1;
        }
    }
    int found = root_path(m->dir, rest, out, n)""",
         """            strlcpy(out, candidate, n); free(roots); return 1;
        }
        const char *path = rest + strspn(rest, "/");
        const char *sub = strchr(path, '/');
        if (sub && !strncmp(sub, "/rom/", 5) &&
            (!strncmp(path, "rom_switch/", 11) || !strncmp(path, "rom_switch_en/", 14) ||
             !strncmp(path, "rom_ps4/", 8) || !strncmp(path, "rom_ps4_patch/", 14)) &&
            root_path(root, sub, candidate, sizeof candidate) && !access(candidate, F_OK)) {
            strlcpy(out, candidate, n); free(roots); return 1;
        }
    }
    int found = root_path(m->dir, rest, out, n)""")
    ])
    patch(host / "loader.c", [
        ("static void map_image(module_t *m, const char *dir);",
         '#include "diva_plugin.inc"\nstatic void map_image(module_t *m, const char *dir);'),
        ("memcpy(m->base, raw, fl); memcpy(a, raw + fl, sz - fl); free(raw); revert_cuts(m, dir); install_key_page(m);",
         "memcpy(m->base, raw, fl); memcpy(a, raw + fl, sz - fl); free(raw); revert_cuts(m, dir); install_key_page(m);\n        diva_plugin_boot(m);")
    ])
    present = "NVN(nvnQueuePresentTexture, void, NVNqueue *q, NVNwindow *w, int idx) {"
    patch(engine / "gfx/nvn/hle_nvn.c",[
        (present, present + "\n    extern void diva_plugin_frame(void);\n    diva_plugin_frame();")
    ])
    header = android / "overlay_layout.h"
    old = "OVM_DIVA_GRAPHICS, OVM_FPS, OVM_SR, OVM_SHARP"
    if old in header.read_text(encoding="utf-8"):
        patch(header, [(old,"OVM_DIVA_GRAPHICS, OVM_FPS, OVM_DIVA_HOME, OVM_SHARP")])
    patch(header, [
        ("OVM_AUDIO, OVM_TOUCH,", "OVM_AUDIO, OVM_TOUCH, OVM_DIVA_HOME,"),
        ("{OVM_OVERLAY, OVM_TOUCH, OVM_MENU_BTN, OVM_OPACITY, OVM_EDIT, OVM_ZONE, OVM_RUMBLE, OVM_PAD, OVM_AUDIO}",
         "{OVM_OVERLAY, OVM_MENU_BTN, OVM_OPACITY, OVM_EDIT, OVM_ZONE, OVM_RUMBLE, OVM_PAD, OVM_AUDIO, -1}")
    ])
    patch(android / "overlay_layout.h",[
        ("OVM_DISPLAY, OVM_RESUME, OVM_TAB, OVM_N", "OVM_DISPLAY, OVM_RESUME, OVM_TAB, OVM_DIVA_GRAPHICS, OVM_N"),
        ("{OVM_FPS, OVM_SR, OVM_SHARP, OVM_DISPLAY, OVM_MODE, OVM_EXPORT, OVM_IMPORT, OVM_EXTERNAL_SIZE, -1}",
         "{OVM_DIVA_GRAPHICS, OVM_FPS, OVM_DIVA_HOME, OVM_SHARP, OVM_DISPLAY, OVM_MODE, OVM_EXPORT, OVM_IMPORT, OVM_EXTERNAL_SIZE}")
    ])
    patch(android / "front_android.c",[
        ('static void ed_open(void); static void sp_open(void); static void save_export(void);',
         'static void ed_open(void); static void sp_open(void); static void save_export(void);\nstatic jmethodID diva_graphics_method;'),
        ('    if (activity_class) diva_editor_method =', '''    if (activity_class) diva_graphics_method = (*env)->GetMethodID(env, activity_class, "openGraphics", "()V");
    if ((*env)->ExceptionCheck(env)) (*env)->ExceptionClear(env);
    if (activity_class) diva_editor_method ='''),
        ('    else if (item == OVM_EXPORT) {', '''    else if (item == OVM_DIVA_GRAPHICS) { menu_java(diva_graphics_method, "Graphics"); }
    else if (item == OVM_EXPORT) {''')
    ])
    patch(android / "gfx_vk_present.c",[
        ('    case OVM_EDIT: return TR("Edit layout",', '    case OVM_DIVA_GRAPHICS: return "Graphics";\n    case OVM_EDIT: return TR("Edit layout",'),
        ('    case OVM_EDIT: return TR("Edit",', '    case OVM_DIVA_GRAPHICS: return "Open";\n    case OVM_EDIT: return TR("Edit",'),
        ('    if (menu >= 0) g_fg_menu = now;', '''    extern float diva_screen_dim(void);
    float dim = diva_screen_dim();
    if (menu < 0 && dim > 0) ov_rect(cb,0,0,W,H,bx-2,by-2,bx+2,by+2,dim);
    if (menu >= 0) g_fg_menu = now;''')
    ])

    patch(android / "front_android.c", [
        ('#include "diva_controls.inc"', 'static jmethodID diva_home_method;\n#include "diva_controls.inc"'),
        ("    if (activity_class) diva_graphics_method =", """    if (activity_class) diva_home_method = (*env)->GetMethodID(env, activity_class, "returnHome", "()V");
    if ((*env)->ExceptionCheck(env)) (*env)->ExceptionClear(env);
    if (activity_class) diva_graphics_method ="""),
        ("    else if (item == OVM_EDIT) {", """    else if (item == OVM_DIVA_HOME) { menu_java(diva_home_method,"Main menu"); return; }
    else if (item == OVM_EDIT) {""")
    ])
    patch(android / "gfx_vk_present.c", [
        ('    case OVM_DIVA_GRAPHICS: return "Graphics";', '    case OVM_DIVA_HOME: return "Return to main menu";\n    case OVM_DIVA_GRAPHICS: return "Graphics";'),
        ('    case OVM_DIVA_GRAPHICS: return "Open";', '    case OVM_DIVA_HOME: return "Exit";\n    case OVM_DIVA_GRAPHICS: return "Open";')
    ])
    patch(android / "perf_android.c", [
        ("static _Atomic int g_fps_pin = -1;", """#include <jni.h>
static _Atomic int g_fps_pin = -1;
static _Atomic int diva_warm;
JNIEXPORT void JNICALL Java_org_megamix_launcher_TrialGame_thermalLimit(JNIEnv *env,jclass cls,jboolean warm){
    (void)env; (void)cls;
    atomic_store(&diva_warm, warm != 0);
}"""),
        ("    return atomic_load(&g_adapt) && !atomic_load(&g_game_mode_performance);",
         "    return atomic_load(&diva_warm) || (atomic_load(&g_adapt) && !atomic_load(&g_game_mode_performance));"),
        ("int v = dm_pacing_pin();","int v = atomic_load(&diva_warm) ? 30 : dm_pacing_pin();"),
        ("if (H.increase && over >= 3", "if (!atomic_load(&diva_warm) && H.increase && over >= 3"),
        ("    int r = ANativeWindow_setFrameRate(w,", """    const char *request = getenv("DIVAMIX_REFRESH");
    if(request && !atomic_load(&diva_warm)) fps=atoi(request);
    int r = ANativeWindow_setFrameRate(w,""")
    ])

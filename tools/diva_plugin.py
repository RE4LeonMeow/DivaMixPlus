"""Android bindings for the US game settings and pause-menu editor."""
from pathlib import Path
from mali_present import patch

def configure_plugin(engine):
    source = Path(__file__).resolve().parents[1]
    android = engine / "android"
    host = engine / "host"
    (host / "diva_plugin.inc").write_bytes((source / "trial/plugin.inc").read_bytes())
    (host / "diva_camera.inc").write_bytes((source / "trial/camera.inc").read_bytes())
    # A portable rom/ replacement may be requested through a platform subroot.
    # Check the literal path first within each layer, then the portable file.
    if 'root_path(root, sub, candidate, sizeof candidate)' not in (host / "hle_fs.c").read_text(encoding="utf-8"):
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
    patch(host / "hle_fs.c", [
        ('        if (root_path(root, rest, candidate, sizeof candidate) && !access(candidate, F_OK)) {',
         """        if (root_path(root, rest, candidate, sizeof candidate) && !access(candidate, F_OK)) {
            const char *leaf=strrchr(rest,'/');
            if(leaf && (!strcmp(leaf,"/pv_db.txt") || !strcmp(leaf,"/pv_field.txt") ||
                    !strcmp(leaf,"/stage_data.bin") || !strcmp(leaf,"/mot_db.farc") ||
                    !strcmp(leaf,"/auth_3d_db.bin") || !strcmp(leaf,"/obj_db.bin") ||
                    !strcmp(leaf,"/tex_db.bin") || !strcmp(leaf,"/spr_db.bin") || !strcmp(leaf,"/aet_db.bin"))){
                struct stat st;
                if(stat(candidate,&st)==0)LOG("[DivaMix+] song table %s (%lld bytes)",leaf+1,(long long)st.st_size);
            }""")
    ])
    patch(host / "hle_fs.c", [
        ('            root_path(root, sub, candidate, sizeof candidate) && !access(candidate, F_OK)) {',
         """            root_path(root, sub, candidate, sizeof candidate) && !access(candidate, F_OK)) {
            if(!strncmp(sub,"/rom/auth_3d/CAMPV",18) || !strncmp(sub,"/rom/rob/mot_PV",15))
                LOG("[DivaMix+] mod scene file %.42s",sub);""")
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
    if "OVM_PAD, OVM_AUDIO, -1}" in header.read_text(encoding="utf-8"):
        patch(header,[("OVM_PAD, OVM_AUDIO, -1}", "OVM_PAD, OVM_AUDIO, OVM_CAMERA}")])
    patch(header, [
        ("OVM_AUDIO, OVM_TOUCH,", "OVM_AUDIO, OVM_TOUCH, OVM_DIVA_HOME,"),
        ("{OVM_OVERLAY, OVM_TOUCH, OVM_MENU_BTN, OVM_OPACITY, OVM_EDIT, OVM_ZONE, OVM_RUMBLE, OVM_PAD, OVM_AUDIO}",
         "{OVM_OVERLAY, OVM_MENU_BTN, OVM_OPACITY, OVM_EDIT, OVM_ZONE, OVM_RUMBLE, OVM_PAD, OVM_AUDIO, OVM_CAMERA}"),
        ("OVM_ZONE, OVM_EXTERNAL_SIZE, OVM_DISPLAY", "OVM_ZONE, OVM_EXTERNAL_SIZE, OVM_CAMERA, OVM_PV_CLEAN, OVM_DISPLAY"),
        ("OVM_ROW_GRAPH, -1, -1, -1, -1}", "OVM_ROW_GRAPH, OVM_PV_CLEAN, -1, -1, -1}")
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
    ])
    # The NDK 31 host also runs on API 29. A strong reference would prevent
    # Android 10 from loading the whole library, even before the first frame.
    perf = android / "perf_android.c"
    text = perf.read_text(encoding="utf-8")
    if 'dlsym(RTLD_DEFAULT, "ANativeWindow_setFrameRate")' not in text:
        anchor = '    int r = ANativeWindow_setFrameRate(w, (float)fps, ANATIVEWINDOW_FRAME_RATE_COMPATIBILITY_FIXED_SOURCE);'
        extra = '' if 'getenv("DIVAMIX_REFRESH")' in text else """    const char *request = getenv("DIVAMIX_REFRESH");
    if(request && !atomic_load(&diva_warm)) fps=atoi(request);
"""
        patch(perf, [(anchor,extra+"""    typedef int32_t (*diva_set_rate)(ANativeWindow *,float,int8_t);
    diva_set_rate set_rate=(diva_set_rate)dlsym(RTLD_DEFAULT, "ANativeWindow_setFrameRate");
    if(!set_rate)return;
    int r=set_rate(w,(float)fps,ANATIVEWINDOW_FRAME_RATE_COMPATIBILITY_FIXED_SOURCE);""")])

    # Update engines which already have the first pad remap applied.
    front=android / "front_android.c"
    remap="    b=diva_remap(p,b,pad_labels(),&lx,&ly,&rx,&ry);\n"
    current=front.read_text(encoding="utf-8")
    # Normalize old test hosts with duplicate mapping, then install one pass.
    if remap in current:
        clean=current.replace(remap,"")
        if "diva_pv_input(1," in clean:
            clean=clean.replace("    if(!p){\n        ly=-ly;ry=-ry;",remap+"    if(!p){\n        ly=-ly;ry=-ry;")
        if current!=clean:front.write_text(clean,encoding="utf-8",newline="\n")
    (android / "diva_gamepad.inc").write_bytes((source / "trial/gamepad.inc").read_bytes())
    patch(android / "front_android.c",[
        ("static void pad_publish(int p) {", '#include "diva_gamepad.inc"\nstatic void pad_publish(int p) {'),
        ("    dm_pad_set_player(p, b, lx, -ly, rx, -ry);", """    b=diva_remap(p,b,pad_labels(),&lx,&ly,&rx,&ry);
    if(!p){
        ly=-ly;ry=-ry;
        diva_pv_input(1,&b,&lx,&ly,&rx,&ry);
        ly=-ly;ry=-ry;
    }
    dm_pad_set_player(p, b, lx, -ly, rx, -ry);"""),
        ("    g_noslot[i] = g_noslot[--g_nnoslot];   // (it holds a slot now)", """    diva_pad_attach(p,key);
    g_noslot[i] = g_noslot[--g_nnoslot];   // (it holds a slot now)""")
    ])

    patch(front,[
        ('#include "diva_gamepad.inc"', '''extern int diva_pv_clean(void);
extern void diva_pv_reset_input(void);
extern void diva_pv_toggle(int);
extern void diva_pv_input(int,uint64_t*,int32_t*,int32_t*,int32_t*,int32_t*);
#include "diva_gamepad.inc"'''),
        ("    dm_input_set(btn, lx, ly, rx, ry);", """    diva_pv_input(0,&btn,&lx,&ly,&rx,&ry);
    dm_input_set(btn, lx, ly, rx, ry);"""),
        ("    else if (item == OVM_AUDIO) {", """    else if (item == OVM_CAMERA || item == OVM_PV_CLEAN) {
        diva_pv_toggle(item==OVM_PV_CLEAN); return;
    }
    else if (item == OVM_AUDIO) {"""),
        ("int dm_overlay_visible(void) { return", "int dm_overlay_visible(void) { if(diva_pv_clean())return 2; return"),
        ("int dm_overlay_fps(void) { return", "int dm_overlay_fps(void) { if(diva_pv_clean())return 0; return"),
        ("    atomic_store(&g_menu_hi, hi); atomic_store(&g_menu_scroll, 0);", "    diva_pv_reset_input();\n    atomic_store(&g_menu_hi, hi); atomic_store(&g_menu_scroll, 0);")
    ])
    patch(android / "gfx_vk_present.c",[
        ('    case OVM_DIVA_HOME: return "Return to main menu";', '''    case OVM_CAMERA: return "PV Freecam";
    case OVM_PV_CLEAN: return "Clean PV view";
    case OVM_DIVA_HOME: return "Return to main menu";'''),
        ('    case OVM_DIVA_HOME: return "Exit";', '''    case OVM_CAMERA: case OVM_PV_CLEAN: {
        extern int diva_pv_status(int);
        int state=diva_pv_status(it==OVM_PV_CLEAN);
        return state<0?"PV only":state?"On":"Off";
    }
    case OVM_DIVA_HOME: return "Exit";''')
    ])

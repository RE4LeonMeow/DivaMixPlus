/* Saved values are fractions of the gamepad viewport. A zero width uses the
 * porter's layout, including its phone/tablet selection and global scale. */
static _Atomic int diva_boxes[DM_AOV_N][5];
static jmethodID diva_editor_method;

int diva_box(int index, float out[5]) {
    if (index < 0 || index >= DM_AOV_N ||
        !atomic_load_explicit(&diva_boxes[index][2], memory_order_acquire)) return 0;
    for (int k = 0; k < 5; k++) out[k] = atomic_load(&diva_boxes[index][k]) / 10000.f;
    return 1;
}

JNIEXPORT void JNICALL Java_org_megamix_launcher_TrialGame_setControl(
        JNIEnv *env, jclass cls, jstring name, jfloatArray values) {
    (void)cls;
    const char *key = (*env)->GetStringUTFChars(env, name, NULL);
    if (!key) return;
    int i = ctl_named(key);
    (*env)->ReleaseStringUTFChars(env, name, key);
    if (i < 0) return;
    if (!values) { atomic_store(&diva_boxes[i][2], 0); return; }
    if ((*env)->GetArrayLength(env, values) != 5) return;
    float v[5];
    (*env)->GetFloatArrayRegion(env, values, 0, 5, v);
    for (int k = 0; k < 5; k++) if (!isfinite(v[k]) || v[k] < 0 || v[k] > 1) return;
    if (v[2] < .01f || v[3] < .01f) return;
    for (int k = 0; k < 5; k++) if (k != 2) atomic_store(&diva_boxes[i][k], lroundf(v[k] * 10000));
    atomic_store_explicit(&diva_boxes[i][2], lroundf(v[2] * 10000), memory_order_release);
}

JNIEXPORT jfloatArray JNICALL Java_org_megamix_launcher_LayoutEditor_defaultBox(
        JNIEnv *env, jclass cls, jstring name, jint width, jint height, jint dpi) {
    (void)cls;
    float W = width, H = height;
    if (W <= 0 || H <= 0) return NULL;
    const char *key = (*env)->GetStringUTFChars(env, name, NULL);
    if (!key) return NULL;
    int i = ctl_named(key);
    (*env)->ReleaseStringUTFChars(env, name, key);
    if (i < 0) return NULL;
    // Reset must use the stock layout, even when the game already has an override.
    const ov_ctl *layout = OV_LAYOUTS[ov_layout_for_size(width,height)];
    const ov_ctl *control = &layout[i];
    float face = layout[ctl_named("a")].w;
    float requested = OV_MIN_MM * dpi / (face * H * 25.4f);
    float scale = ov_fit_scale(layout, W, H, fminf(1.45f, fmaxf(1, requested)));
    float xScale = control->ax == .5f ? 1 : scale;
    float x = control->ax + control->x * xScale * H / W;
    float y = control->ax == .5f || ov_beside(layout,control)
        ? control->y*scale : 1-(1-control->y)*scale;
    float v[5] = {x, y, control->w*scale*H/W, control->h*scale, 1};
    jfloatArray result = (*env)->NewFloatArray(env, 5);
    if (result) (*env)->SetFloatArrayRegion(env, result, 0, 5, v);
    return result;
}

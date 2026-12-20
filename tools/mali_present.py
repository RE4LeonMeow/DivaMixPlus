"""Adapt nx2android v0.5.0's presentation pass for Mali without dynamic rendering."""


def patch(path, replacements):
    source = path.read_text(encoding="utf-8")
    result = source
    for before, after in replacements:
        if after in result:
            continue
        if result.count(before) != 1:
            raise RuntimeError(f"Unexpected {path.name} revision at {before[:60]}")
        result = result.replace(before, after)
    if source != result:
        path.write_text(result, encoding="utf-8", newline="\n")


def configure(android):
    patch(android / "gfx_vk_present.c", [
        ("static VkRenderPass ov_rp(void) {", """static VkRenderPass diva_clear_rp;
static VkRenderPass ov_rp(void) {"""),
        ("    fmt = g_sfmt;\n    VkAttachmentDescription a", """    if (diva_clear_rp) {
        vkDestroyRenderPass(V.dev, diva_clear_rp, NULL);
        diva_clear_rp = VK_NULL_HANDLE;
    }
    fmt = g_sfmt;
    VkAttachmentDescription a"""),
        ("    return g_ov.rp;\n}", """    if (g_ov.rp && V.props.vendorID == 0x13b5) {
        a.loadOp = VK_ATTACHMENT_LOAD_OP_CLEAR;
        if (vkCreateRenderPass(V.dev, &ci, NULL, &diva_clear_rp) != VK_SUCCESS)
            diva_clear_rp = VK_NULL_HANDLE;
    }
    return g_ov.rp;
}"""),
        ("        if (!r) r = vkCreateGraphicsPipelines(V.dev, V.pcache, 1, &ci, NULL, &g_sr.pipe);", """        if (!V.has_dynrender) {
            ci.pNext = NULL;
            ci.renderPass = diva_clear_rp;
        }
        if (!r) r = vkCreateGraphicsPipelines(V.dev, V.pcache, 1, &ci, NULL, &g_sr.pipe);"""),
        ("    int sr = sr_on() && dw * 16 >= cw * 17 && V.has_dynrender && im->samples == 1 && im->layers == 1 && im->d == 1 && sr_ready(k, im);", """    int upscale = sr_on() && dw * 16 >= cw * 17;
    VkFramebuffer composed_fb = upscale && !V.has_dynrender && !turned && V.props.vendorID == 0x13b5
        && (im->usage & VK_IMAGE_USAGE_SAMPLED_BIT) ? ov_fb(idx) : VK_NULL_HANDLE;
    int sr = upscale && (V.has_dynrender || (composed_fb && diva_clear_rp))
        && im->samples == 1 && im->layers == 1 && im->d == 1 && sr_ready(k, im);"""),
        ("        vkCmdBeginRendering(cb, &ri);\n        VkViewport vp", """        if (V.has_dynrender) vkCmdBeginRendering(cb, &ri);
        else {
            VkRenderPassBeginInfo pass = {VK_STRUCTURE_TYPE_RENDER_PASS_BEGIN_INFO, NULL,
                diva_clear_rp, composed_fb, {{0, 0}, g_sext}, 1, &black};
            vkCmdBeginRenderPass(cb, &pass, VK_SUBPASS_CONTENTS_INLINE);
        }
        VkViewport vp"""),
        ("        vkCmdEndRendering(cb);\n        lay = VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL;",
         "        if (V.has_dynrender) vkCmdEndRendering(cb); else vkCmdEndRenderPass(cb);\n        lay = VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL;"),
    ])

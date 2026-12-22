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

    # The game runs at 1x on the G99. A transfer clear + scaled blit +
    # LOAD on the next pass costs tile bandwidth even for a 1:1 image.
    # Sample once and draw the touch overlay in the same pass instead.
    # Never substitute this path for SGSR, external displays or rotation.
    present=android / "gfx_vk_present.c"
    legacy="""    int upscale = sr_on() && dw * 16 >= cw * 17;
    VkFramebuffer composed_fb = upscale && !V.has_dynrender && !turned && V.props.vendorID == 0x13b5
        && (im->usage & VK_IMAGE_USAGE_SAMPLED_BIT) ? ov_fb(idx) : VK_NULL_HANDLE;
    int sr = upscale && (V.has_dynrender || (composed_fb && diva_clear_rp))
        && im->samples == 1 && im->layers == 1 && im->d == 1 && sr_ready(k, im);"""
    original="    int sr = sr_on() && dw * 16 >= cw * 17 && V.has_dynrender && im->samples == 1 && im->layers == 1 && im->d == 1 && sr_ready(k, im);"
    patch(present, [
        (legacy if legacy in present.read_text(encoding="utf-8") else original,
         """    int upscale = sr_on() && dw * 16 >= cw * 17;
    int mali_sample = !turned && V.props.vendorID == 0x13b5 && (im->usage & VK_IMAGE_USAGE_SAMPLED_BIT);
    int native_copy = mali_sample && !external && ovon && !upscale && cw==dw && ch==dh &&
        (im->fmt==VK_FORMAT_R8G8B8A8_UNORM || im->fmt==VK_FORMAT_B8G8R8A8_UNORM ||
         im->fmt==VK_FORMAT_R8G8B8A8_SRGB || im->fmt==VK_FORMAT_B8G8R8A8_SRGB);
    VkFramebuffer composed_fb = (upscale || native_copy) && !V.has_dynrender && mali_sample ? ov_fb(idx) : VK_NULL_HANDLE;
    int compose = (upscale || native_copy) && (V.has_dynrender || (composed_fb && diva_clear_rp))
        && im->samples == 1 && im->layers == 1 && im->d == 1 && sr_ready(k, im);
    int sr = upscale && compose;
    static int diva_last_copy=-1;
    if(ovon && V.props.vendorID==0x13b5 && diva_last_copy!=(compose && native_copy)){
        diva_last_copy=compose && native_copy;
        VKLOG("[DivaMix+] Mali single pass %d, %dx%d into %dx%d, fmt %d, sampled %d",diva_last_copy,cw,ch,dw,dh,im->fmt,!!mali_sample);
    }"""),
        ("    if (sr) {\n        // One rendering scope", "    if (compose) {\n        // One rendering scope"),
        ("vk_window_bottom_up() ? 1.0f : 0.0f, (float)sh / 100.0f};",
         "vk_window_bottom_up() ? 1.0f : 0.0f, native_copy ? -1.0f : (float)sh / 100.0f};")
    ])
    patch(android / "shaders/sr.frag", [
        ("    color.xyz = textureLod(ps0, vTex.xy, 0.0).xyz;",
         """    color.xyz = textureLod(ps0, vTex.xy, 0.0).xyz;
    if (s.sharp < 0.0) {
        outColor = vec4(color.xyz, 1.0);
        return;
    }""")
    ])
    configure_overlay(android, present)
    configure_native_copy(android, present)


def configure_native_copy(android, present):
    # Keep the existing pipeline for upscaling and as a fallback. Only an
    # unrotated 1:1 Mali copy can use integer texels at the pixel centres.
    fragment = android / "shaders/diva_copy.frag"
    code = """#version 450
layout(push_constant) uniform S { vec4 vp; vec4 dst; vec4 uv; float flip; float sharp; } s;
layout(set=0, binding=0) uniform sampler2D ps0;
layout(location=0) in vec4 vTex;
layout(location=0) out vec4 outColor;
void main() {
    ivec2 size=ivec2(s.vp.zw);
    ivec2 pixel=clamp(ivec2(vTex.xy*s.vp.zw),ivec2(0),size-1);
    outColor=vec4(texelFetch(ps0,pixel,0).rgb,1.0);
}
"""
    if not fragment.exists() or fragment.read_text(encoding="utf-8") != code:
        fragment.write_text(code, encoding="utf-8", newline="\n")
    patch(present, [
        ('#include "sr_frag.spv.h"', '#include "sr_frag.spv.h"\n#include "diva_copy_frag.spv.h"'),
        ("static int sr_ready(uint32_t k, vkimg_t *im) {", """static VkPipeline diva_native_pipe;
static int sr_ready(uint32_t k, vkimg_t *im) {"""),
        ("    if (g_sr.pfmt != g_sfmt) {", """    if (g_sr.pfmt != g_sfmt) {
        if(diva_native_pipe){
            vkDestroyPipeline(V.dev,diva_native_pipe,NULL);
            diva_native_pipe=VK_NULL_HANDLE;
        }"""),
        ("""        if (!r) r = vkCreateGraphicsPipelines(V.dev, V.pcache, 1, &ci, NULL, &g_sr.pipe);
        vk_pipeline_cache_changed();""", """        if (!r) r = vkCreateGraphicsPipelines(V.dev, V.pcache, 1, &ci, NULL, &g_sr.pipe);
        if(!r && V.props.vendorID==0x13b5){
            VkShaderModule copy;
            fc.codeSize=sizeof diva_copy_frag_spv;
            fc.pCode=diva_copy_frag_spv;
            if(vkCreateShaderModule(V.dev,&fc,NULL,&copy)==VK_SUCCESS){
                ss[1].module=copy;
                if(vkCreateGraphicsPipelines(V.dev,V.pcache,1,&ci,NULL,&diva_native_pipe)!=VK_SUCCESS)
                    diva_native_pipe=VK_NULL_HANDLE;
                vkDestroyShaderModule(V.dev,copy,NULL);
            }
            VKLOG("[DivaMix+] Mali native copy pipeline %s",diva_native_pipe?"ready":"fallback");
        }
        vk_pipeline_cache_changed();"""),
        ("vkCmdBindPipeline(cb, VK_PIPELINE_BIND_POINT_GRAPHICS, g_sr.pipe);",
         "vkCmdBindPipeline(cb, VK_PIPELINE_BIND_POINT_GRAPHICS, native_copy && diva_native_pipe ? diva_native_pipe : g_sr.pipe);"),
    ])


def configure_overlay(android, present):
    patch(present, [
        # 128 bytes is the Vulkan minimum. Alpha stays at byte 32 for
        # overlay.frag. Each graph draw carries 20 bars and their palette.
        ("typedef struct { float pos[4], uv[4], alpha; } ov_quad;",
         """typedef struct { float pos[4], uv[4], alpha, graph, red[2], bars[20]; } ov_quad;
_Static_assert(sizeof(ov_quad)==128, "overlay push constant layout");"""),
        ("""    for (int i = 0; i < c; i++) {
        float hh = fmaxf(1, fminf(ms[i], 3 * tg) / (3 * tg) * gh);
        ov_fps_blk(cb, ms[i] <= tg * 1.15f ? SP_GREEN : ms[i] <= tg * 1.6f ? SP_AMBER : SP_RED, x1 - (i + 1) * sw, y1 - hh, x1 - i * sw, y1, 0.95f);
    }""", """    float W=g_sext.width,H=g_sext.height,tw=g_ov.w,th=g_ov.h+g_ov.sh+g_ov.ph+g_ov.gh;
    ov_quad q={{0,y1*2/H-1,sw*2/W,0},
               {g_ov.sp[SP_GREEN][0]/tw,g_ov.sp[SP_GREEN][1]/th,
                g_ov.sp[SP_AMBER][0]/tw,g_ov.sp[SP_AMBER][1]/th},
               .95f,1,{g_ov.sp[SP_RED][0]/tw,g_ov.sp[SP_RED][1]/th},{0}};
    for(int base=0;base<c;base+=20){
        q.pos[0]=(x1-base*sw)*2/W-1;
        int n=c-base<20?c-base:20;
        for(int i=0;i<n;++i){
            float m=ms[base+i],h=fmaxf(1,fminf(m,3*tg)/(3*tg)*gh)*2/H;
            q.bars[i]=m<=tg*1.15f?h:m<=tg*1.6f?-h:4+h;
        }
        vkCmdPushConstants(cb,g_ov.layout,VK_SHADER_STAGE_VERTEX_BIT|VK_SHADER_STAGE_FRAGMENT_BIT,0,sizeof q,&q);
        vkCmdDraw(cb,6,n,0,0);
    }""")
    ])
    patch(android / "shaders/overlay.vert", [
        ("uniform Q { vec4 pos; vec4 uv; } q;",
         "uniform Q { vec4 pos; vec4 uv; float alpha; float graph; vec2 red; float bars[20]; } q;"),
        ("    uv = mix(q.uv.xy, q.uv.zw, c);", """    if(q.graph!=0.0){
        float bar=q.bars[gl_InstanceIndex];
        uv=bar>=4.0?q.red:bar<0.0?q.uv.zw:q.uv.xy;
        float h=bar>=4.0?bar-4.0:abs(bar);
        gl_Position=vec4(q.pos.x-(float(gl_InstanceIndex)+1.0-c.x)*q.pos.z,
                         q.pos.y-(1.0-c.y)*h,0.0,1.0);
        return;
    }
    uv = mix(q.uv.xy, q.uv.zw, c);""")
    ])

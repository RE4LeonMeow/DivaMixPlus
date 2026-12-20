/* Included in nx2android's hle_fs.c by Package-NxTrial.py. These two movies have
 * separate Ogg soundtracks. Let the player see only their video and text tracks. */
static uint64_t diva_audio_tag[sizeof g_fmode];

typedef struct { uint64_t data, end; char type[4]; } diva_box;

static uint64_t diva_uint(const uint8_t *bytes, unsigned count) {
    uint64_t value = 0;
    for (unsigned i = 0; i < count; ++i) value = (value << 8) | bytes[i];
    return value;
}

static int diva_next_box(int fd, uint64_t at, uint64_t limit, diva_box *box) {
    uint8_t header[8];
    if (at > limit || limit - at < 8 || pread(fd, header, 8, at) != 8) return 0;
    uint64_t size = diva_uint(header, 4), prefix = 8;
    memcpy(box->type, header + 4, 4);
    if (size == 1) {
        if (limit - at < 16 || pread(fd, header, 8, at + 8) != 8) return 0;
        size = diva_uint(header, 8);
        prefix = 16;
    } else if (!size) size = limit - at;
    if (size < prefix || size > limit - at) return 0;
    box->data = at + prefix;
    box->end = at + size;
    return 1;
}

static int diva_child(int fd, diva_box parent, const char *type, diva_box *child) {
    for (uint64_t at = parent.data; diva_next_box(fd, at, parent.end, child); at = child->end)
        if (!memcmp(child->type, type, 4)) return 1;
    return 0;
}

static uint64_t diva_find_audio_tag(int fd, const char *path, uint64_t size) {
    const char *rel = strchr(path, ':');
    if (!rel || strncmp(path, "rom:", 4)) return 0;
    while (*++rel == '/') {}
    if (strncmp(rel, "rom_switch_en/rom/movie/", 24) == 0) rel += 24;
    else if (strncmp(rel, "rom_switch/rom/movie/", 21) == 0) rel += 21;
    else return 0;
    if (strcmp(rel, "SEGAlogo_Attack_White_Ver.4.mp4") && strcmp(rel, "MEGA39sOP.mp4")) return 0;

    diva_box file = {.end = size}, movie, track, media, handler;
    if (!diva_child(fd, file, "moov", &movie)) return 0;
    for (uint64_t at = movie.data; diva_next_box(fd, at, movie.end, &track); at = track.end) {
        char type[4];
        if (!memcmp(track.type, "trak", 4) && diva_child(fd, track, "mdia", &media)
                && diva_child(fd, media, "hdlr", &handler) && handler.end - handler.data >= 12
                && pread(fd, type, 4, handler.data + 8) == 4 && !memcmp(type, "soun", 4)) {
            LOG("[DivaMix+] Using the separate game soundtrack for %s", rel);
            return at + 4;
        }
    }
    return 0;
}

static void diva_movie_read(uint64_t handle, int64_t offset, uint8_t *dst, size_t count) {
    if (handle >= sizeof g_fmode || offset < 0) return;
    uint64_t tag = diva_audio_tag[handle], start = (uint64_t)offset;
    if (!tag || start >= tag + 4 || (start < tag && tag - start >= count)) return;
    for (unsigned i = 0; i < 4; ++i)
        if (tag + i >= start && tag + i - start < count) dst[tag + i - start] = "free"[i];
}

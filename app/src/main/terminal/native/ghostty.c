#include <jni.h>
#include <ghostty/vt.h>
#include <stdlib.h>

#define JNI(name) Java_com_wycstudios_runner_android_terminal_Ghostty_##name
#define VT ((Engine *)(intptr_t)handle)

extern void runner_restore_snapshot(GhosttyTerminal terminal, int32_t codepoint);

typedef struct {
    GhosttyTerminal term;
    GhosttyRenderState state;
    GhosttyRenderStateRowIterator rows;
    GhosttyRenderStateRowCells cells;
    GhosttyKeyEncoder key;
    GhosttyMouseEncoder mouse;
    GhosttyMouseEncoderSize size;
} Engine;

static void destroy(Engine *e) {
    if (!e) return;
    ghostty_mouse_encoder_free(e->mouse);
    ghostty_key_encoder_free(e->key);
    ghostty_render_state_row_cells_free(e->cells);
    ghostty_render_state_row_iterator_free(e->rows);
    ghostty_render_state_free(e->state);
    ghostty_terminal_free(e->term);
    free(e);
}

JNIEXPORT jlong JNICALL JNI(create)(JNIEnv *env, jobject self) {
    Engine *e = calloc(1, sizeof(*e));
    if (!e) return 0;
    // Leave WRITE_PTY unset. Only runnerd may answer terminal queries.
    if (ghostty_terminal_new(NULL, &e->term, 80, 24) ||
        ghostty_render_state_new(NULL, &e->state) ||
        ghostty_render_state_row_iterator_new(NULL, &e->rows) ||
        ghostty_render_state_row_cells_new(NULL, &e->cells) ||
        ghostty_key_encoder_new(NULL, &e->key) ||
        ghostty_mouse_encoder_new(NULL, &e->mouse)) {
        destroy(e);
        return 0;
    }
    size_t bytes = 16 * 1024 * 1024;
    ghostty_terminal_set(e->term, GHOSTTY_TERMINAL_OPT_SCROLLBACK_MAX_BYTES, &bytes);
    size_t lines = 10000;
    ghostty_terminal_set(e->term, GHOSTTY_TERMINAL_OPT_SCROLLBACK_MAX_LINES, &lines);
    return (jlong)(intptr_t)e;
}

JNIEXPORT void JNICALL JNI(free)(JNIEnv *env, jobject self, jlong handle) {
    destroy(VT);
}

JNIEXPORT jboolean JNICALL JNI(resize)(JNIEnv *env, jobject self, jlong handle,
        jint cols, jint rows, jint width, jint height) {
    Engine *e = VT;
    if (ghostty_terminal_resize(e->term, cols, rows, width, height)) return false;
    e->size = (GhosttyMouseEncoderSize){
        .size = sizeof(e->size), .cell_width = width, .cell_height = height,
        .screen_width = (uint32_t)cols * width, .screen_height = (uint32_t)rows * height,
    };
    ghostty_mouse_encoder_set(e->mouse, GHOSTTY_MOUSE_ENCODER_OPT_SIZE, &e->size);
    return true;
}

JNIEXPORT void JNICALL JNI(write)(JNIEnv *env, jobject self, jlong handle,
        jbyteArray bytes, jint suffix, jint preceding) {
    jsize len = (*env)->GetArrayLength(env, bytes);
    jbyte *data = (*env)->GetByteArrayElements(env, bytes, NULL);
    if (!data) return;
    int split = suffix < 0 ? len : (suffix > len ? 0 : len - suffix);
    ghostty_terminal_vt_write(VT->term, (uint8_t *)data, split);
    if (suffix >= 0) {
        runner_restore_snapshot(VT->term, preceding);
        ghostty_terminal_vt_write(VT->term, (uint8_t *)data + split, len - split);
    }
    (*env)->ReleaseByteArrayElements(env, bytes, data, JNI_ABORT);
}

static bool mode(Engine *e, GhosttyMode id) {
    GhosttyTerminalModeConfig config = {.mode = id};
    ghostty_terminal_get(e->term, GHOSTTY_TERMINAL_DATA_MODE, &config);
    return config.value;
}

JNIEXPORT jboolean JNICALL JNI(mode)(JNIEnv *env, jobject self, jlong handle, jint number) {
    return mode(VT, ghostty_mode_new(number, false));
}

JNIEXPORT jboolean JNICALL JNI(alternate)(JNIEnv *env, jobject self, jlong handle) {
    GhosttyTerminalScreen screen;
    ghostty_terminal_get(VT->term, GHOSTTY_TERMINAL_DATA_ACTIVE_SCREEN, &screen);
    return screen == GHOSTTY_TERMINAL_SCREEN_ALTERNATE;
}

JNIEXPORT void JNICALL JNI(scroll)(JNIEnv *env, jobject self, jlong handle, jint lines) {
    GhosttyTerminalScrollViewport scroll = {
        .tag = lines ? GHOSTTY_TERMINAL_SCROLL_VIEWPORT_DELTA : GHOSTTY_TERMINAL_SCROLL_VIEWPORT_BOTTOM,
        .value.delta = lines,
    };
    ghostty_terminal_scroll_viewport(VT->term, scroll);
}

static jbyteArray bytes(JNIEnv *env, const uint8_t *data, size_t len) {
    jbyteArray result = (*env)->NewByteArray(env, len);
    if (result && len) (*env)->SetByteArrayRegion(env, result, 0, len, (const jbyte *)data);
    return result;
}

JNIEXPORT jbyteArray JNICALL JNI(key)(JNIEnv *env, jobject self, jlong handle,
        jint code, jint mods, jint unshifted) {
    GhosttyKeyEvent event;
    if (ghostty_key_event_new(NULL, &event)) return bytes(env, NULL, 0);
    ghostty_key_event_set_action(event, GHOSTTY_KEY_ACTION_PRESS);
    ghostty_key_event_set_key(event, code);
    ghostty_key_event_set_mods(event, mods);
    ghostty_key_event_set_unshifted_codepoint(event, unshifted);
    ghostty_key_encoder_set_from_terminal(VT->key, VT->term);
    uint8_t data[128];
    size_t len = 0;
    GhosttyResult rc = ghostty_key_encoder_encode(VT->key, event, data, sizeof(data), &len);
    ghostty_key_event_free(event);
    return bytes(env, data, rc ? 0 : len);
}

JNIEXPORT jbyteArray JNICALL JNI(mouse)(JNIEnv *env, jobject self, jlong handle,
        jint button, jboolean release, jfloat col, jfloat row) {
    Engine *e = VT;
    GhosttyMouseEvent event;
    if (ghostty_mouse_event_new(NULL, &event)) return bytes(env, NULL, 0);
    ghostty_mouse_event_set_action(event, release ? GHOSTTY_MOUSE_ACTION_RELEASE : GHOSTTY_MOUSE_ACTION_PRESS);
    ghostty_mouse_event_set_button(event, button);
    ghostty_mouse_event_set_position(event, (GhosttyMousePosition){
        col * e->size.cell_width, row * e->size.cell_height,
    });
    ghostty_mouse_encoder_set_from_terminal(e->mouse, e->term);
    uint8_t data[128];
    size_t len = 0;
    GhosttyResult rc = ghostty_mouse_encoder_encode(e->mouse, event, data, sizeof(data), &len);
    ghostty_mouse_event_free(event);
    return bytes(env, data, rc ? 0 : len);
}

JNIEXPORT jbyteArray JNICALL JNI(paste)(JNIEnv *env, jobject self, jlong handle, jbyteArray text) {
    size_t size = (*env)->GetArrayLength(env, text);
    char *data = malloc(size + 1);
    if (!data) return bytes(env, NULL, 0);
    (*env)->GetByteArrayRegion(env, text, 0, size, (jbyte *)data);
    size_t len = 0;
    bool bracketed = mode(VT, GHOSTTY_MODE_BRACKETED_PASTE);
    ghostty_paste_encode(data, size, bracketed, NULL, 0, &len);
    uint8_t *out = malloc(len + 1);
    if (!out || ghostty_paste_encode(data, size, bracketed, out, len, &len)) len = 0;
    jbyteArray result = bytes(env, out, len);
    free(data);
    free(out);
    return result;
}

JNIEXPORT jbyteArray JNICALL JNI(link)(JNIEnv *env, jobject self, jlong handle, jint x, jint y) {
    GhosttyGridRef ref;
    GhosttyPoint point = {.tag = GHOSTTY_POINT_TAG_VIEWPORT, .value.coordinate = {x, y}};
    if (ghostty_terminal_grid_ref(VT->term, point, &ref)) return NULL;
    uint8_t uri[8192];
    size_t len;
    if (ghostty_grid_ref_hyperlink_uri(&ref, uri, sizeof(uri), &len) || !len) return NULL;
    return bytes(env, uri, len);
}

static GhosttyColorRgb rgb(uint32_t argb) {
    return (GhosttyColorRgb){argb >> 16, argb >> 8, argb};
}

static jint argb(GhosttyColorRgb color) {
    return 0xff000000u | color.r << 16 | color.g << 8 | color.b;
}

JNIEXPORT void JNICALL JNI(theme)(JNIEnv *env, jobject self, jlong handle,
        jintArray colors, jint shape, jboolean blinking) {
    jint values[19];
    (*env)->GetIntArrayRegion(env, colors, 0, 19, values);
    GhosttyColorRgb fg = rgb(values[0]), bg = rgb(values[1]), cursor = rgb(values[2]);
    GhosttyColorRgb palette[256];
    ghostty_terminal_get(VT->term, GHOSTTY_TERMINAL_DATA_COLOR_PALETTE_DEFAULT, &palette);
    for (int i = 0; i < 16; i++) palette[i] = rgb(values[3 + i]);
    ghostty_terminal_set(VT->term, GHOSTTY_TERMINAL_OPT_COLOR_PALETTE, &palette);
    ghostty_terminal_set(VT->term, GHOSTTY_TERMINAL_OPT_COLOR_FOREGROUND, &fg);
    ghostty_terminal_set(VT->term, GHOSTTY_TERMINAL_OPT_COLOR_BACKGROUND, &bg);
    ghostty_terminal_set(VT->term, GHOSTTY_TERMINAL_OPT_COLOR_CURSOR, &cursor);
    GhosttyCursorStyle style = shape;
    bool blink = blinking;
    ghostty_terminal_set(VT->term, GHOSTTY_TERMINAL_OPT_DEFAULT_CURSOR_STYLE, &style);
    ghostty_terminal_set(VT->term, GHOSTTY_TERMINAL_OPT_DEFAULT_CURSOR_BLINK, &blink);
}

static void put(JNIEnv *env, jobjectArray frame, int index, const jint *data, int len) {
    jintArray row = (*env)->NewIntArray(env, len);
    if (!row) return;
    (*env)->SetIntArrayRegion(env, row, 0, len, data);
    (*env)->SetObjectArrayElement(env, frame, index, row);
    (*env)->DeleteLocalRef(env, row);
}

#define CELL(field, ptr) ghostty_render_state_row_cells_get(e->cells, GHOSTTY_RENDER_STATE_ROW_CELLS_DATA_##field, ptr)
#define STATE(field, ptr) ghostty_render_state_get(e->state, GHOSTTY_RENDER_STATE_DATA_##field, ptr)

JNIEXPORT jobjectArray JNICALL JNI(frame)(JNIEnv *env, jobject self, jlong handle, jboolean force) {
    Engine *e = VT;
    if (ghostty_render_state_update(e->state, e->term)) return NULL;
    uint16_t cols, rows;
    GhosttyRenderStateDirty dirty;
    GhosttyRenderStateCursor cursor = GHOSTTY_INIT_SIZED(GhosttyRenderStateCursor);
    GhosttyRenderStateColors colors = GHOSTTY_INIT_SIZED(GhosttyRenderStateColors);
    STATE(COLS, &cols);
    STATE(ROWS, &rows);
    STATE(DIRTY, &dirty);
    STATE(CURSOR, &cursor);
    STATE(COLORS, &colors);
    STATE(ROW_ITERATOR, &e->rows);

    jobjectArray frame = (*env)->NewObjectArray(env, rows + 1, (*env)->FindClass(env, "[I"), NULL);
    if (!frame) return NULL;
    bool visible = cursor.visible && cursor.viewport_has_value;
    jint header[] = {cols, argb(colors.background), visible ? cursor.viewport_x - cursor.wide_tail : -1,
        visible ? cursor.viewport_y : -1, cursor.visual_style, cursor.blinking,
        argb(colors.cursor_has_value ? colors.cursor : colors.foreground)};
    put(env, frame, 0, header, 7);

    // A null row reuses the View's display list. Other rows start with the soft-wrap bit,
    // then one record per cell: style + width, foreground, background, length, codepoints.
    enum { MAX_GRAPHEME = 64 };
    jint *row = malloc((1 + cols * (4 + MAX_GRAPHEME)) * sizeof(jint));
    if (!row) return NULL;
    int y = 0;
    while (ghostty_render_state_row_iterator_next(e->rows)) {
        y++;
        bool changed = false;
        ghostty_render_state_row_get(e->rows, GHOSTTY_RENDER_STATE_ROW_DATA_DIRTY, &changed);
        if (!force && dirty != GHOSTTY_RENDER_STATE_DIRTY_FULL && !changed) continue;
        GhosttyRow raw;
        bool wrap = false;
        ghostty_render_state_row_get(e->rows, GHOSTTY_RENDER_STATE_ROW_DATA_RAW, &raw);
        ghostty_row_get(raw, GHOSTTY_ROW_DATA_WRAP, &wrap);
        row[0] = wrap;
        int n = 1;
        ghostty_render_state_row_get(e->rows, GHOSTTY_RENDER_STATE_ROW_DATA_CELLS, &e->cells);
        while (ghostty_render_state_row_cells_next(e->cells)) {
            GhosttyCell cell;
            GhosttyCellWide wide;
            GhosttyStyle style;
            GhosttyColorRgb fg, bg;
            CELL(RAW, &cell);
            ghostty_cell_get(cell, GHOSTTY_CELL_DATA_WIDE, &wide);
            CELL(STYLE, &style);
            if (CELL(FG_COLOR, &fg)) fg = colors.foreground;
            if (CELL(BG_COLOR, &bg)) bg = colors.background;
            row[n++] = style.flags | (wide << 16);
            row[n++] = argb(fg);
            row[n++] = argb(bg);
            GhosttyCodepointBuffer buf = {.ptr = (uint32_t *)&row[n + 1], .cap = MAX_GRAPHEME};
            CELL(GRAPHEMES_BUF, &buf);
            int count = buf.len > MAX_GRAPHEME ? MAX_GRAPHEME : (int)buf.len;
            row[n++] = count;
            n += count;
        }
        put(env, frame, y, row, n);
        if ((*env)->ExceptionCheck(env)) break;
    }
    free(row);
    ghostty_render_state_clean(e->state);
    return frame;
}

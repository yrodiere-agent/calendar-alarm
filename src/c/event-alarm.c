#include <pebble.h>

// One persistent record per (occurrence, original reminder deadline).
enum { EMPTY, PENDING, SNOOZED, HANDLED, QUEUED, QUEUED_SNOOZE };
enum { ROWS = 24, FIRST_ROW = 100, WAKE_ID = 10, SETTINGS = 11 };
typedef struct {
  uint32_t occurrence, deadline, due, state;
  char title[64];
  uint32_t start, all_day;
} Reminder;
typedef struct { uint32_t snooze, timeout, catchup; } Settings;
static Settings settings = {600, 30, 43200};
static Reminder rows[ROWS];
static Window *window;
static TextLayer *heading, *body, *actions;
static Layer *button_band;
static char start_text[40];
static bool phone_session;
static uint32_t close_after;
static int ringing = -1;
static uint32_t expires, next_buzz;
static time_t armed;
static bool wakeup_expected;
static char details[96];

static bool save(int i) {
  if (persist_write_data(FIRST_ROW + i, &rows[i], sizeof(Reminder)) != sizeof(Reminder)) {
    APP_LOG(APP_LOG_LEVEL_ERROR, "Could not persist reminder %d", i);
    return false;
  }
  return true;
}

static void stop(void) {
  ringing = -1;
  vibes_cancel();
}

static void snooze(time_t now) {
  Reminder *r = &rows[ringing];
  r->due = now + settings.snooze;
  r->state = SNOOZED;
  save(ringing);
  stop();
}

static void draw_band(Layer *layer, GContext *ctx) {
  GRect b = layer_get_bounds(layer);
  graphics_context_set_fill_color(ctx, GColorBlack);
  graphics_fill_rect(ctx, b, 0, GCornerNone);
  graphics_context_set_text_color(ctx, GColorWhite);
  graphics_draw_text(ctx, "Zz", fonts_get_system_font(FONT_KEY_GOTHIC_18_BOLD),
      GRect(0, b.size.h / 4 - 12, b.size.w, 24), GTextOverflowModeTrailingEllipsis,
      GTextAlignmentCenter, NULL);
  graphics_context_set_stroke_color(ctx, GColorWhite);
  graphics_context_set_stroke_width(ctx, 3);
  int x = b.size.w / 2, y = 3 * b.size.h / 4;
  graphics_draw_line(ctx, GPoint(x-4, y-4), GPoint(x+4, y+4));
  graphics_draw_line(ctx, GPoint(x-4, y+4), GPoint(x+4, y-4));
}

static void alarm_details(uint32_t now) {
  Reminder *event = &rows[ringing];
  time_t start = event->start;
  if (start) {
    strftime(start_text, sizeof(start_text), event->all_day ? "%a %d %b · All day" : "%a %H:%M",
             event->all_day ? gmtime(&start) : localtime(&start));
  } else snprintf(start_text, sizeof(start_text), "Calendar alarm");
  details[0] = 0;
  uint32_t after = now;
  for (int line = 0; line < 2; line++) {
    time_t earliest = 0;
    for (int i = 0; i < ROWS; i++) {
      if (rows[i].occurrence == event->occurrence && rows[i].state == PENDING &&
          rows[i].due > after && (!earliest || rows[i].due < (uint32_t)earliest))
        earliest = rows[i].due;
    }
    if (!earliest) break;
    char formatted[24];
    strftime(formatted, sizeof(formatted), "%a %H:%M", localtime(&earliest));
    size_t used = strlen(details);
    snprintf(details + used, sizeof(details) - used, "%s%s", line ? "\n" : "Next: ", formatted);
    after = earliest;
  }
}

static void reconcile(bool alarm_finished) {
  uint32_t now = time(NULL);
  int due = -1, next = -1;
  for (int i = 0; i < ROWS; i++) {
    Reminder *r = &rows[i];
    if (r->state == EMPTY || r->state == HANDLED) continue;
    bool obsolete = r->state == PENDING && r->due < now && now - r->due > settings.catchup;
    for (int j = 0; j < ROWS; j++) {
      Reminder *other = &rows[j];
      if (other->state && other->occurrence == r->occurrence &&
          other->deadline > r->deadline && other->deadline <= now) obsolete = true;
    }
    if (obsolete) {
      r->state = HANDLED;
      save(i);
      if (ringing == i) stop();
      continue;
    }
    if (r->due <= now) {
      if (r->state == PENDING || r->state == SNOOZED) {
        r->state = r->state == PENDING ? QUEUED : QUEUED_SNOOZE;
        save(i);
      }
      if (due < 0 || r->due < rows[due].due) due = i;
    } else if (next < 0 || r->due < rows[next].due) {
      next = i;
    }
  }
  if (ringing >= 0 && now >= expires) {
    snooze(expires);
    reconcile(true);
    return;
  }
  if (ringing < 0 && due >= 0) {
    phone_session = false;
    ringing = due;
    expires = now + settings.timeout;
    next_buzz = now;
  }
  if (ringing >= 0 && now >= next_buzz) {
    vibes_double_pulse();
    next_buzz = now + 3;
  }
  time_t target = next < 0 ? 0 : rows[next].due;
  wakeup_expected = target != 0;
  if (target != armed) {
    wakeup_cancel_all();
    armed = 0;
    if (target) {
      WakeupId id = wakeup_schedule(target, 0, true);
      if (id >= 0) {
        armed = target;
        persist_write_int(WAKE_ID, id);
      } else APP_LOG(APP_LOG_LEVEL_ERROR, "Wakeup failed: %ld", (long)id);
    }
  }
  if ((alarm_finished || (phone_session && now >= close_after)) && ringing < 0 && target == armed) {
    window_stack_pop(false);
    return;
  }
  layer_set_hidden(button_band, ringing < 0);
  if (phone_session && ringing < 0) {
    text_layer_set_text(heading, "Event Alarm");
    text_layer_set_text(body, "Syncing reminders…");
    text_layer_set_text(actions, "");
    return;
  }
  if (ringing >= 0) alarm_details(now);
  text_layer_set_text(heading, ringing >= 0 ? start_text : "Event Alarm");
  text_layer_set_text(body, ringing >= 0 ? rows[ringing].title :
                      next >= 0 ? rows[next].title : "No reminders scheduled");
  if (ringing < 0 && next >= 0) {
    time_t at = rows[next].due;
    strftime(details, sizeof(details), "%a %H:%M", localtime(&at));
  } else if (ringing < 0) details[0] = 0;
  text_layer_set_text(actions, details);
}

static uint32_t integer(DictionaryIterator *d, uint32_t key) {
  Tuple *t = dict_find(d, key);
  return t && t->type == TUPLE_UINT && t->length == 4 ? t->value->uint32 : 0;
}

static void acknowledge(DictionaryIterator *d) {
  uint32_t request = integer(d, MESSAGE_KEY_Request);
  if (!request) return;
  DictionaryIterator *reply;
  if (app_message_outbox_begin(&reply) == APP_MSG_OK) {
    dict_write_uint32(reply, MESSAGE_KEY_Applied, request);
    app_message_outbox_send();
  }
}

static void receive(DictionaryIterator *d, void *ctx) {
  if (integer(d, MESSAGE_KEY_Version) != 1) return;
  if (phone_session) close_after = time(NULL) + 15;
  if (integer(d, MESSAGE_KEY_Finish)) {
    if (phone_session) close_after = time(NULL) + 1;
    acknowledge(d);
    return;
  }
  if (dict_find(d, MESSAGE_KEY_SnoozeSeconds)) {
    Settings updated = {integer(d, MESSAGE_KEY_SnoozeSeconds),
                        integer(d, MESSAGE_KEY_TimeoutSeconds),
                        integer(d, MESSAGE_KEY_CatchupSeconds)};
    if (!updated.snooze || updated.snooze > 86400 || !updated.timeout ||
        updated.timeout > 86400 || updated.catchup > 604800 ||
        !dict_find(d, MESSAGE_KEY_CatchupSeconds)) return;
    if (persist_write_data(SETTINGS, &updated, sizeof(updated)) != sizeof(updated)) return;
    settings = updated;
  }
  uint32_t occ = integer(d, MESSAGE_KEY_Occurrence), deadline = integer(d, MESSAGE_KEY_Deadline);
  if (!occ || !deadline) { reconcile(false); acknowledge(d); return; }
  int slot = -1;
  uint32_t now = time(NULL);
  for (int i = 0; i < ROWS; i++) {
    if (rows[i].occurrence == occ && rows[i].deadline == deadline && rows[i].state) {
      slot = i;
      break;
    }
    if (slot < 0 && (!rows[i].state || (rows[i].state == HANDLED &&
        ((occ == UINT32_MAX && rows[i].occurrence == occ && deadline > rows[i].deadline) ||
         (now > rows[i].deadline && now - rows[i].deadline > 604800))))) slot = i;
  }
  if (slot < 0 && integer(d, MESSAGE_KEY_Cancel)) { acknowledge(d); return; }
  if (slot < 0) { APP_LOG(APP_LOG_LEVEL_ERROR, "Reminder storage full"); return; }
  Reminder *r = &rows[slot];
  Reminder previous = *r;
  bool matches = r->occurrence == occ && r->deadline == deadline;
  if (integer(d, MESSAGE_KEY_Cancel)) {
    if (matches && (r->state == PENDING || r->state == QUEUED) && slot != ringing) r->state = EMPTY;
    else { acknowledge(d); return; }
  } else {
    Tuple *title = dict_find(d, MESSAGE_KEY_Title);
    if (!title || title->type != TUPLE_CSTRING || title->length < 2 ||
        title->length > sizeof(r->title)) return;
    if (!matches || !r->state) *r = (Reminder){occ, deadline, deadline, PENDING, "", 0, 0};
    if (dict_find(d, MESSAGE_KEY_EventStart)) {
      r->start = integer(d, MESSAGE_KEY_EventStart);
      r->all_day = integer(d, MESSAGE_KEY_AllDay);
    }
    snprintf(r->title, sizeof(r->title), "%s", title->value->cstring);
  }
  if (!save(slot)) {
    *r = previous;
    return;
  }
  reconcile(false);
  if (armed || !wakeup_expected) acknowledge(d);
}

static void click(ClickRecognizerRef rec, void *ctx) {
  ButtonId button = click_recognizer_get_button_id(rec);
  if (ringing < 0) {
    if (button == BUTTON_ID_BACK) window_stack_pop(true);
    return;
  }
  if (button == BUTTON_ID_DOWN) {
    rows[ringing].state = HANDLED;
    save(ringing);
    stop();
  } else {
    snooze(time(NULL));
  }
  reconcile(true);
}

static void configure(void *ctx) {
  window_single_click_subscribe(BUTTON_ID_UP, click);
  window_single_click_subscribe(BUTTON_ID_BACK, click);
  window_single_click_subscribe(BUTTON_ID_DOWN, click);
}

static TextLayer *label(int y, int h, const char *font) {
  Layer *root = window_get_root_layer(window);
  int w = layer_get_bounds(root).size.w;
  int margin = PBL_IF_ROUND_ELSE(22, 4);
  TextLayer *layer = text_layer_create(GRect(margin, y, w - 2*margin - 22, h));
  text_layer_set_font(layer, fonts_get_system_font(font));
  text_layer_set_text_alignment(layer, GTextAlignmentCenter);
  layer_add_child(root, text_layer_get_layer(layer));
  return layer;
}

static void tick(struct tm *t, TimeUnits units) { reconcile(false); }
static void wake(WakeupId id, int32_t cookie) { armed = 0; reconcile(false); }

int main(void) {
  for (int i = 0; i < ROWS; i++) persist_read_data(FIRST_ROW+i, &rows[i], sizeof(Reminder));
  persist_read_data(SETTINGS, &settings, sizeof(settings));
  if (persist_exists(WAKE_ID)) wakeup_query(persist_read_int(WAKE_ID), &armed);
  window = window_create();
  int h = layer_get_bounds(window_get_root_layer(window)).size.h;
  heading = label(h/9, 28, FONT_KEY_GOTHIC_18_BOLD);
  body = label(h/3 - 10, h/3 + 10, FONT_KEY_GOTHIC_24_BOLD);
  actions = label(2*h/3, h/3, FONT_KEY_GOTHIC_18);
  int w = layer_get_bounds(window_get_root_layer(window)).size.w;
  button_band = layer_create(GRect(w - PBL_IF_ROUND_ELSE(36, 24), 0, 24, h));
  layer_set_update_proc(button_band, draw_band);
  layer_add_child(window_get_root_layer(window), button_band);
  phone_session = launch_reason() == APP_LAUNCH_PHONE;
  close_after = time(NULL) + 15;
  window_set_click_config_provider(window, configure);
  window_stack_push(window, true);
  wakeup_service_subscribe(wake);
  tick_timer_service_subscribe(SECOND_UNIT, tick);
  app_message_register_inbox_received(receive);
  app_message_open(192, 64);
  reconcile(false);
  app_event_loop();
  tick_timer_service_unsubscribe();
  layer_destroy(button_band);
  text_layer_destroy(actions);
  text_layer_destroy(body);
  text_layer_destroy(heading);
  window_destroy(window);
}

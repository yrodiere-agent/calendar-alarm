#include <pebble.h>

#include "reminder.h"
#include "history.h"

typedef struct { uint32_t snooze, timeout, catchup, backlight, vibration; } Settings;
static Settings settings = {600, 30, 43200, 5, 0};
static Reminder rows[ROWS];
static Handled history[HISTORY_SIZE];
enum { HISTORY_KEY = 200 };
static Window *window;
static TextLayer *heading, *body, *actions;
static ActionBarLayer *action_bar;
static GBitmap *snooze_icon, *dismiss_icon;
static char start_text[40];
static bool phone_session;
static uint32_t close_after;
enum { INSTALLATION_KEY = 14, CACHE_REVISION_KEY = 15 };
static uint32_t installation;
static AppTimer *confirmation;
static bool dismissed;
static int ringing = -1;
static uint32_t expires, next_buzz;
static time_t armed;
static time_t requested_fallback, worker_armed;
static bool close_when_armed;
static bool wakeup_expected;
static uint32_t cache_request;
static char details[96];

static bool save(int i) {
  if (persist_write_data(FIRST_ROW + i, &rows[i], sizeof(Reminder)) != sizeof(Reminder)) {
    APP_LOG(APP_LOG_LEVEL_ERROR, "Could not persist reminder %d", i);
    return false;
  }
  return true;
}

// Keep the full persisted row until the compact record is durable.
static void archive_handled(int row) {
  Reminder *r = &rows[row];
  int slot = history_slot(history, r->occurrence, time(NULL));
  if (slot < 0) return;
  if (history[slot].occurrence != r->occurrence || history[slot].deadline < r->deadline) {
    Handled previous = history[slot];
    history[slot] = (Handled){r->occurrence, r->deadline};
    int page = slot / HANDLED_PER_PAGE;
    size_t bytes = HANDLED_PER_PAGE * sizeof(Handled);
    if (persist_write_data(HISTORY_KEY + page, &history[page * HANDLED_PER_PAGE], bytes) != (int)bytes) {
      history[slot] = previous;
      return;
    }
  }
  status_t result = persist_delete(FIRST_ROW + row);
  if (result == S_TRUE || result == E_DOES_NOT_EXIST) r->state = EMPTY;
}

static const uint32_t triple[] = {150, 100, 150, 100, 150};
static const uint32_t short_long[] = {150, 120, 450};
static const uint32_t long_short[] = {450, 120, 150};

static void vibrate(void) {
  switch (settings.vibration) {
    case 1: vibes_short_pulse(); break;
    case 2: vibes_double_pulse(); break;
    case 3: vibes_long_pulse(); break;
    case 4: vibes_enqueue_custom_pattern((VibePattern){short_long, ARRAY_LENGTH(short_long)}); break;
    case 5: vibes_enqueue_custom_pattern((VibePattern){long_short, ARRAY_LENGTH(long_short)}); break;
    default: vibes_enqueue_custom_pattern((VibePattern){triple, ARRAY_LENGTH(triple)}); break;
  }
}

static uint32_t light_until;

static void release_light(void) {
  if (light_until) {
    light_enable(false);
    light_until = 0;
  }
}

static void stop(void) {
  release_light();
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

static void alarm_details(uint32_t now) {
  Reminder *event = &rows[ringing];
  time_t start = event->start;
  if (start) {
    strftime(start_text, sizeof(start_text), event->all_day ? "All day · %d %b" : "%a %H:%M",
             event->all_day ? gmtime(&start) : localtime(&start));
  } else snprintf(start_text, sizeof(start_text), "Calendar alarm");
  GRect heading_bounds = layer_get_bounds(text_layer_get_layer(heading));
  GFont heading_font = fonts_get_system_font(FONT_KEY_GOTHIC_24_BOLD);
  GSize heading_size = graphics_text_layout_get_content_size(start_text, heading_font,
      GRect(0, 0, heading_bounds.size.w, 1024), GTextOverflowModeWordWrap, GTextAlignmentCenter);
  text_layer_set_font(heading, heading_size.h <= heading_bounds.size.h ? heading_font :
                      fonts_get_system_font(FONT_KEY_GOTHIC_18_BOLD));
  details[0] = 0;
  uint32_t after = now;
  for (int line = 0; line < 2; line++) {
    time_t earliest = 0;
    for (int i = 0; i < ROWS; i++) {
      if (rows[i].occurrence == event->occurrence && pending(&rows[i]) &&
          rows[i].due > after && (!earliest || rows[i].due < (uint32_t)earliest))
        earliest = rows[i].due;
    }
    if (!earliest) break;
    char formatted[24];
    strftime(formatted, sizeof(formatted), "%a %H:%M", localtime(&earliest));
    size_t used = strlen(details);
    snprintf(details + used, sizeof(details) - used, "%s%s", line ? "\n" : "Next: ", formatted);
    GRect room = layer_get_bounds(text_layer_get_layer(actions));
    GSize needed = graphics_text_layout_get_content_size(details, fonts_get_system_font(FONT_KEY_GOTHIC_18),
        GRect(0, 0, room.size.w, 1024), GTextOverflowModeWordWrap, GTextAlignmentCenter);
    if (needed.h > room.size.h) {
      details[used] = 0;
      break;
    }
    after = earliest;
  }
}

static void fit_alarm_title(const char *title) {
  GRect frame = layer_get_bounds(text_layer_get_layer(body));
  int height = layer_get_bounds(window_get_root_layer(window)).size.h;
  GRect body_frame = layer_get_frame(text_layer_get_layer(body));
  int bottom = height - PBL_IF_ROUND_ELSE(height / 8, 3);
  int available = bottom - body_frame.origin.y;
  const char *sizes[] = {FONT_KEY_GOTHIC_28_BOLD, FONT_KEY_GOTHIC_24_BOLD, FONT_KEY_GOTHIC_18_BOLD};
  for (unsigned i = 0; i < ARRAY_LENGTH(sizes); i++) {
    GFont font = fonts_get_system_font(sizes[i]);
    GSize needed = graphics_text_layout_get_content_size(title, font,
        GRect(0, 0, frame.size.w, 1024), GTextOverflowModeWordWrap, GTextAlignmentCenter);
    if (needed.h + 4 > available && i + 1 < ARRAY_LENGTH(sizes)) continue;
    text_layer_set_font(body, font);
    body_frame.size.h = (available < needed.h + 4 ? available : needed.h + 4);
    layer_set_frame(text_layer_get_layer(body), body_frame);
    int y = body_frame.origin.y + body_frame.size.h;
    layer_set_frame(text_layer_get_layer(actions),
                    GRect(body_frame.origin.x, y, body_frame.size.w, bottom - y));
    break;
  }
}

static void alarm_colors(void) {
#ifdef PBL_COLOR
  uint32_t rgb = ringing >= 0 ? rows[ringing].color : 0;
  GColor bg = rgb ? GColorFromRGB(rgb >> 16, rgb >> 8, rgb) : GColorWhite;
  // Linear sRGB luminance for the four levels of each Pebble color channel.
  static const int linear[] = {0, 91, 402, 1000};
  int luminance = 213 * linear[bg.r] + 715 * linear[bg.g] + 72 * linear[bg.b];
  GColor fg = luminance > 179000 ? GColorBlack : GColorWhite;
  window_set_background_color(window, bg);
  text_layer_set_text_color(heading, fg);
  text_layer_set_text_color(body, fg);
  text_layer_set_text_color(actions, fg);
#endif
}

static void request_fallback(uint32_t target) {
  requested_fallback = target;
  if (!app_worker_is_running()) {
    app_worker_launch();
    return;
  }
  AppWorkerMessage message = {.data0 = target >> 16, .data1 = target & 0xffff};
  app_worker_send_message(ARM_FALLBACK, &message);
}

static bool reconcile(bool alarm_finished) {
  if (alarm_finished) close_when_armed = true;
  uint32_t now = time(NULL);
  bool connected = connection_service_peek_pebble_app_connection();
  uint32_t floor = persist_read_int(CONNECTED_THROUGH);
  uint32_t offline_firing = persist_read_int(OFFLINE_RING_DEADLINE);
  int due = -1, next = -1;
  for (int i = 0; i < ROWS; i++) {
    Reminder *r = &rows[i];
    if (r->state == EMPTY || r->state == HANDLED) continue;
    if (pending(r) && r->end && now >= r->end) {
      r->state = EMPTY;
      save(i);
      continue;
    }
    if (offline_eligible(r, floor) && r->deadline == offline_firing) {
      authorize_ring(r, now);
      save(i);
    }
    if (r->state == OFFLINE_CACHE &&
        (connected || !offline_eligible(r, floor) || r->due > now)) continue;
    bool obsolete = already_handled(history, r->occurrence, r->deadline) ||
                    (pending(r) && r->due < now && now - r->due > settings.catchup);
    for (int j = 0; j < ROWS; j++) {
      Reminder *other = &rows[j];
      if (other->state && other->occurrence == r->occurrence &&
          !(other->state == OFFLINE_CACHE && (connected || !offline_eligible(other, floor))) && other->deadline > r->deadline && other->deadline <= now) obsolete = true;
    }
    if (obsolete) {
      r->state = HANDLED;
      if (save(i)) archive_handled(i);
      if (ringing == i) stop();
      continue;
    }
    if (r->due <= now) {
      if (pending(r) || r->state == SNOOZED) {
        r->state = pending(r) ? QUEUED : QUEUED_SNOOZE;
        save(i);
      }
      if (due < 0 || r->due < rows[due].due) due = i;
    } else if (next < 0 || r->due < rows[next].due) {
      next = i;
    }
  }
  if (ringing >= 0 && now >= expires) {
    snooze(expires);
    return reconcile(true);
  }
  if (ringing < 0 && due >= 0) {
    phone_session = false;
    ringing = due;
    close_when_armed = false;
    if (settings.backlight) {
      light_enable(true);
      light_until = now + settings.backlight;
    }
    fit_alarm_title(rows[due].title);
    expires = now + settings.timeout;
    next_buzz = now;
  }
  if (light_until && now >= light_until) release_light();
  if (ringing >= 0 && now >= next_buzz) {
    vibrate();
    next_buzz = now + 3;
  }
  time_t target = next < 0 ? 0 : rows[next].due;
  wakeup_expected = target != 0;
  if (target != requested_fallback) requested_fallback = 0;
  if (target != worker_armed) worker_armed = 0;
  if (target != armed && (!worker_armed || target != worker_armed)) {
    wakeup_cancel_all();
    armed = 0;
    if (target) {
      WakeupId id = wakeup_schedule(target, 0, true);
      if (id >= 0) {
        armed = target;
        persist_write_int(WAKE_ID, id);
      } else {
        APP_LOG(APP_LOG_LEVEL_WARNING, "Using worker for wakeup: %ld", (long)id);
        request_fallback(target);
      }
    }
  }
  bool session_expired = phone_session && now >= close_after;
  if ((close_when_armed || session_expired) && !confirmation && ringing < 0 &&
      (target == armed || (worker_armed && target == worker_armed))) {
    if (window_stack_contains_window(window)) window_stack_pop(false);
    return false;
  }
  alarm_colors();
  layer_set_hidden(action_bar_layer_get_layer(action_bar), ringing < 0 && !confirmation);
  if (confirmation && ringing < 0) {
    text_layer_set_text(heading, "");
    text_layer_set_text(body, dismissed ? "Dismissed" : "Snoozed");
    text_layer_set_text(actions, "");
    return true;
  }
  if (phone_session && ringing < 0) {
    text_layer_set_text(heading, "Calendar Alarm");
    text_layer_set_text(body, "Syncing reminders…");
    text_layer_set_text(actions, "");
    return true;
  }
  if (ringing >= 0) alarm_details(now);
  text_layer_set_text(heading, ringing >= 0 ? start_text : "Calendar Alarm");
  text_layer_set_text(body, ringing >= 0 ? rows[ringing].title :
                      next >= 0 ? rows[next].title : "No reminders scheduled");
  if (ringing < 0 && next >= 0) {
    time_t at = rows[next].due;
    strftime(details, sizeof(details), "%a %H:%M", localtime(&at));
  } else if (ringing < 0) details[0] = 0;
  text_layer_set_text(actions, details);
  return true;
}

static uint32_t integer(DictionaryIterator *d, uint32_t key) {
  Tuple *t = dict_find(d, key);
  return t && t->type == TUPLE_UINT && t->length == 4 ? t->value->uint32 : 0;
}

// One version byte, then little-endian occurrence, reminder and event start,
// an all-day flag and a NUL-terminated UTF-8 title for each cached reminder.
enum { AGENDA_BYTES = 1 + ROWS * (13 + sizeof(rows[0].title)) };

static void write_agenda(DictionaryIterator *reply, uint32_t now) {
  static uint8_t bytes[AGENDA_BYTES];
  uint8_t *next = bytes;
  *next++ = 1;
  for (int i = 0; i < ROWS; i++) {
    const Reminder *row = &rows[i];
    if (row->state != OFFLINE_CACHE || row->deadline <= now) continue;
    const uint32_t fields[] = { row->occurrence, row->deadline, row->start };
    memcpy(next, fields, sizeof(fields));
    next += sizeof(fields);
    *next++ = row->all_day != 0;
    size_t length = strlen(row->title) + 1;
    memcpy(next, row->title, length);
    next += length;
  }
  dict_write_data(reply, MESSAGE_KEY_Agenda, bytes, next - bytes);
}

static void acknowledge_request(uint32_t request, bool include_agenda) {
  if (!request) return;
  DictionaryIterator *reply;
  if (app_message_outbox_begin(&reply) == APP_MSG_OK) {
    dict_write_uint32(reply, MESSAGE_KEY_Applied, request);
    dict_write_uint32(reply, MESSAGE_KEY_CacheRevision, persist_read_int(CACHE_REVISION_KEY));
    dict_write_uint32(reply, MESSAGE_KEY_CacheCapacity, cache_capacity(rows, time(NULL)));
    if (installation) dict_write_uint32(reply, MESSAGE_KEY_Installation, installation);
    if (include_agenda) write_agenda(reply, time(NULL));
    app_message_outbox_send();
  }
}

static void acknowledge(DictionaryIterator *d) {
  acknowledge_request(integer(d, MESSAGE_KEY_Request), integer(d, MESSAGE_KEY_Finish) != 0);
}

static void notify_worker(void) {
  AppWorkerMessage message = {.data0 = cache_request >> 16, .data1 = cache_request & 0xffff};
  app_worker_send_message(CACHE_CHANGED, &message);
}

static void worker_message(uint16_t type, AppWorkerMessage *message) {
  if (type == WORKER_READY) {
    notify_worker();
    if (requested_fallback) request_fallback(requested_fallback);
  }
  uint32_t request = ((uint32_t)message->data0 << 16) | message->data1;
  if (type == FALLBACK_ARMED && request && (time_t)request == requested_fallback) {
    worker_armed = request;
    reconcile(false);
  }
  if (type == CACHE_ACCEPTED && request && request == cache_request) {
    acknowledge_request(request, false);
    cache_request = 0;
  }
}

static void receive(DictionaryIterator *d, void *ctx) {
  if (integer(d, MESSAGE_KEY_Version) != 1) return;
  uint32_t candidate = integer(d, MESSAGE_KEY_Installation);
  if (!installation && candidate && persist_write_int(INSTALLATION_KEY, candidate) == (int)sizeof(candidate))
    installation = candidate;
  if (phone_session) close_after = time(NULL) + 15;
  if (integer(d, MESSAGE_KEY_Finish)) {
    if (phone_session) close_after = time(NULL) + 1;
    acknowledge(d);
    return;
  }
  if (dict_find(d, MESSAGE_KEY_SnoozeSeconds)) {
    Settings updated = {integer(d, MESSAGE_KEY_SnoozeSeconds),
                        integer(d, MESSAGE_KEY_TimeoutSeconds),
                        integer(d, MESSAGE_KEY_CatchupSeconds), settings.backlight, settings.vibration};
    if (dict_find(d, MESSAGE_KEY_BacklightSeconds)) updated.backlight = integer(d, MESSAGE_KEY_BacklightSeconds);
    if (dict_find(d, MESSAGE_KEY_VibrationPattern)) updated.vibration = integer(d, MESSAGE_KEY_VibrationPattern);
    if (updated.backlight > 60 || updated.vibration > 5) return;
    if (!updated.snooze || updated.snooze > 86400 || !updated.timeout ||
        updated.timeout > 86400 || updated.catchup > 604800 ||
        !dict_find(d, MESSAGE_KEY_CatchupSeconds)) return;
    if (persist_write_data(SETTINGS, &updated, sizeof(updated)) != sizeof(updated)) return;
    settings = updated;
  }
  uint32_t occ = integer(d, MESSAGE_KEY_Occurrence), deadline = integer(d, MESSAGE_KEY_Deadline);
  if (!occ || !deadline) { reconcile(false); acknowledge(d); return; }
  if (!integer(d, MESSAGE_KEY_Cancel) && already_handled(history, occ, deadline)) {
    acknowledge(d);
    return;
  }
  int slot = admission_slot(rows, occ, deadline, time(NULL), integer(d, MESSAGE_KEY_RingNow) != 0);
  if (slot < 0 && integer(d, MESSAGE_KEY_Cancel)) { acknowledge(d); return; }
  if (slot < 0) { APP_LOG(APP_LOG_LEVEL_ERROR, "Reminder storage full"); return; }
  Reminder *r = &rows[slot];
  Reminder previous = *r;
  bool matches = r->occurrence == occ && r->deadline == deadline;
  if (integer(d, MESSAGE_KEY_Cancel)) {
    if (!matches || !cancel_pending(r, slot == ringing)) { acknowledge(d); return; }
  } else {
    Tuple *title = dict_find(d, MESSAGE_KEY_Title);
    if (!title || title->type != TUPLE_CSTRING || title->length < 2 ||
        title->length > sizeof(r->title)) return;
    if (!matches && r->state == OFFLINE_CACHE) {
      // Advance first: a failed row write may cause a harmless extra cache refresh.
      uint32_t revision = (uint32_t)persist_read_int(CACHE_REVISION_KEY) + 1;
      if (persist_write_int(CACHE_REVISION_KEY, revision) != (int)sizeof(revision)) return;
    }
    apply_deadline(r, occ, deadline);
    r->color = dict_find(d, MESSAGE_KEY_Color) ? 0x1000000 | integer(d, MESSAGE_KEY_Color) : 0;
    r->end = integer(d, MESSAGE_KEY_EventEnd);
    if (integer(d, MESSAGE_KEY_RingNow) && (!r->end || (uint32_t)time(NULL) < r->end)) authorize_ring(r, time(NULL));
    else if (pending(r)) r->state = integer(d, MESSAGE_KEY_OfflineCache) ? OFFLINE_CACHE : PENDING;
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
  if (r->state == OFFLINE_CACHE) {
    cache_request = integer(d, MESSAGE_KEY_Request);
    if (!app_worker_is_running()) {
      AppWorkerResult result = app_worker_launch();
      if (result != APP_WORKER_RESULT_SUCCESS && result != APP_WORKER_RESULT_ALREADY_RUNNING) return;
    } else {
      notify_worker();
    }
  }
  if (slot == ringing) fit_alarm_title(r->title);
  reconcile(false);
  if (r->state != OFFLINE_CACHE && (armed || worker_armed || !wakeup_expected)) acknowledge(d);
}

static void end_confirmation(void *unused) {
  confirmation = NULL;
  action_bar_layer_clear_icon(action_bar, BUTTON_ID_SELECT);
  reconcile(true);
}

static void click(ClickRecognizerRef rec, void *ctx) {
  ButtonId button = click_recognizer_get_button_id(rec);
  if (ringing < 0) {
    if (button == BUTTON_ID_BACK) window_stack_pop(true);
    return;
  }
  dismissed = button == BUTTON_ID_DOWN;
  if (dismissed) {
    rows[ringing].state = HANDLED;
    if (save(ringing)) archive_handled(ringing);
    stop();
  } else {
    snooze(time(NULL));
  }
  if (confirmation) app_timer_cancel(confirmation);
  action_bar_layer_set_icon_animated(action_bar, BUTTON_ID_SELECT, dismissed ? dismiss_icon : snooze_icon, true);
  confirmation = app_timer_register(240, end_confirmation, NULL);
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
  TextLayer *layer = text_layer_create(GRect(margin, y, w - margin - ACTION_BAR_WIDTH - 4, h));
  text_layer_set_font(layer, fonts_get_system_font(font));
  text_layer_set_background_color(layer, GColorClear);
  text_layer_set_text_alignment(layer, GTextAlignmentCenter);
  layer_add_child(root, text_layer_get_layer(layer));
  return layer;
}

static void tick(struct tm *t, TimeUnits units) { reconcile(false); }
static void wake(WakeupId id, int32_t cookie) { armed = 0; reconcile(false); }

int main(void) {
  installation = persist_read_int(INSTALLATION_KEY);
  for (int i = 0; i < HISTORY_PAGES; i++)
    persist_read_data(HISTORY_KEY + i, &history[i * HANDLED_PER_PAGE], HANDLED_PER_PAGE * sizeof(Handled));
  for (int i = 0; i < ROWS; i++) {
    persist_read_data(FIRST_ROW + i, &rows[i], sizeof(Reminder));
    if (rows[i].state == HANDLED) archive_handled(i);
  }
  persist_read_data(SETTINGS, &settings, sizeof(settings));
  if (persist_exists(WAKE_ID)) wakeup_query(persist_read_int(WAKE_ID), &armed);
  window = window_create();
  int h = layer_get_bounds(window_get_root_layer(window)).size.h;
  heading = label(h/9, 31, FONT_KEY_GOTHIC_24_BOLD);
  body = label(h/9 + 34, h/3 + 10, FONT_KEY_GOTHIC_24_BOLD);
  actions = label(2*h/3, h/3, FONT_KEY_GOTHIC_18);
  action_bar = action_bar_layer_create();
  snooze_icon = gbitmap_create_with_resource(RESOURCE_ID_ICON_SNOOZE);
  dismiss_icon = gbitmap_create_with_resource(RESOURCE_ID_ICON_DISMISS);
  action_bar_layer_set_icon(action_bar, BUTTON_ID_UP, snooze_icon);
  action_bar_layer_set_icon(action_bar, BUTTON_ID_DOWN, dismiss_icon);
  action_bar_layer_set_icon_press_animation(action_bar, BUTTON_ID_UP, ActionBarLayerIconPressAnimationMoveUp);
  action_bar_layer_set_icon_press_animation(action_bar, BUTTON_ID_DOWN, ActionBarLayerIconPressAnimationMoveDown);
  action_bar_layer_set_click_config_provider(action_bar, configure);
  action_bar_layer_add_to_window(action_bar, window);
  phone_session = launch_reason() == APP_LAUNCH_PHONE;
  close_after = time(NULL) + 15;
  wakeup_service_subscribe(wake);
  tick_timer_service_subscribe(SECOND_UNIT, tick);
  app_worker_message_subscribe(worker_message);
  app_message_register_inbox_received(receive);
  app_message_open(192, 64 + AGENDA_BYTES);
  if (reconcile(false)) {
    window_stack_push(window, true);
    app_event_loop();
  }
  release_light();
  tick_timer_service_unsubscribe();
  if (confirmation) app_timer_cancel(confirmation);
  action_bar_layer_destroy(action_bar);
  gbitmap_destroy(snooze_icon);
  gbitmap_destroy(dismiss_icon);
  text_layer_destroy(actions);
  text_layer_destroy(body);
  text_layer_destroy(heading);
  window_destroy(window);
}

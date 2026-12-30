#include <assert.h>
#include <string.h>
#include "pebble_worker.h"
#define main worker_main
#define time fake_time
static time_t fake_time(time_t *);
#include "../../pebble/worker_src/c/cache.c"
#undef main
#undef time

static Reminder stored[ROWS];
static bool connected = true;
static time_t clock_seconds = 100;
static int fallback_time, fallback_acks;
static int floor_value, live_deadline, launches, acknowledgements;
static uint32_t delay;
struct AppTimer { int unused; };
static AppTimer scheduled;

static time_t fake_time(time_t *unused) { return clock_seconds; }
bool connection_service_peek_pebble_app_connection(void) { return connected; }
int32_t persist_read_int(uint32_t key) { if (key == FALLBACK_TIME) return fallback_time; assert(key == CONNECTED_THROUGH); return floor_value; }
int persist_write_int(uint32_t key, int32_t value) {
  if (key == FALLBACK_TIME) fallback_time = value;
  else if (key == OFFLINE_RING_DEADLINE) live_deadline = value;
  else {
    assert(key == CONNECTED_THROUGH);
    floor_value = value;
  }
  return sizeof(value);
}
int persist_read_data(uint32_t key, void *buf, size_t size) {
  assert(size == sizeof(Reminder));
  memcpy(buf, &stored[key - FIRST_ROW], size);
  return size;
}
AppTimer *app_timer_register(uint32_t ms, void (*callback)(void *), void *data) {
  assert(callback == scan);
  delay = ms;
  return &scheduled;
}
void app_timer_cancel(AppTimer *t) { delay = 0; }
void worker_launch_app(void) { launches++; }
void app_worker_send_message(uint8_t type, AppWorkerMessage *message) {
  if (type == CACHE_ACCEPTED) acknowledgements++;
  if (type == FALLBACK_ARMED) fallback_acks++;
}
void connection_service_subscribe(ConnectionHandlers handlers) {}
void app_worker_message_subscribe(void (*callback)(uint16_t, AppWorkerMessage *)) {}
void worker_event_loop(void) {}

int main(void) {
  stored[0] = (Reminder){.state = OFFLINE_CACHE, .deadline = 120};
  stored[1] = (Reminder){.state = OFFLINE_CACHE, .deadline = 180};
  AppWorkerMessage update = {0};
  cache_changed(CACHE_CHANGED, &update);
  assert(acknowledgements == 1 && launches == 0 && delay == 20000);
  clock_seconds = 120;
  scan(NULL);
  assert(launches == 0 && floor_value == 120 && delay == 60000);
  // Calendar cancels the first entry while closed. The watch still has its old copy.
  clock_seconds = 150;
  connected = false;
  connection_changed(false);
  assert(launches == 0 && delay == 30000);
  assert(!offline_eligible(&stored[0], floor_value));
  clock_seconds = 182;
  scan(NULL);
  assert(launches == 1 && live_deadline == 180 && offline_eligible(&stored[1], floor_value));
  scan(NULL);
  assert(launches == 1);
  stored[2] = (Reminder){.state = OFFLINE_CACHE, .deadline = 190, .end = 200};
  clock_seconds = 200;
  scan(NULL);
  assert(launches == 1);
  AppWorkerMessage missing = {.data1 = 209};
  cache_changed(ARM_FALLBACK, &missing);
  assert(fallback_acks == 0);
  stored[3] = (Reminder){.state = SNOOZED, .end = 195, .due = 210};
  connected = true;
  AppWorkerMessage fallback = {.data1 = 210};
  cache_changed(ARM_FALLBACK, &fallback);
  assert(fallback_acks == 1 && delay == 10000);
  clock_seconds = 210;
  scan(NULL);
  assert(launches == 2 && fallback_time == 0);
  scan(NULL);
  assert(launches == 2);
  return 0;
}

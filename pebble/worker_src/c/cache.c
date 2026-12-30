#include <pebble_worker.h>
#include <stddef.h>
#include "../../src/c/reminder.h"

static AppTimer *timer;
static bool fallback_scheduled;
static uint32_t launched_through, timer_deadline;

static void scan(void *unused) {
  uint32_t firing = timer_deadline;
  timer_deadline = 0;
  timer = NULL;
  bool connected = connection_service_peek_pebble_app_connection();
  uint32_t now = time(NULL), next = 0;
  uint32_t floor = persist_read_int(CONNECTED_THROUGH);
  uint32_t retired = floor;
  uint32_t fallback = persist_read_int(FALLBACK_TIME);
  bool found_fallback = false;
  bool launch = false;
  for (int i = 0; i < ROWS; i++) {
    Reminder row = {0};
    if (persist_read_data(FIRST_ROW + i, &row, sizeof(row)) < (int)offsetof(Reminder, end)) continue;
    if (fallback && row.due == fallback && (row.state == SNOOZED || row.state == PENDING)) {
      found_fallback = true;
      if (fallback <= now) {
        persist_write_int(FALLBACK_TIME, 0);
        launch = true;
      } else if (!next || fallback < next) next = fallback;
    }
    if ((row.end && now >= row.end) || !offline_eligible(&row, floor) || row.deadline <= launched_through) continue;
    if (row.deadline <= now) {
      if (connected) {
        if (row.deadline > retired) retired = row.deadline;
      } else {
        launch = true;
        if (row.deadline == firing) persist_write_int(OFFLINE_RING_DEADLINE, firing);
      }
    }
    else if (!next || row.deadline < next) next = row.deadline;
  }
  if (retired > floor) persist_write_int(CONNECTED_THROUGH, retired);
  if (launch) {
    launched_through = now;
    worker_launch_app();
  }
  if (next) {
    timer_deadline = next;
    timer = app_timer_register((next - now) * 1000, scan, NULL);
  }
  fallback_scheduled = found_fallback && (fallback <= now || timer != NULL);
}

static void reschedule(void) {
  if (timer) app_timer_cancel(timer);
  scan(NULL);
}

static void connection_changed(bool connected) {
  // Deadlines in the preceding connected interval belong to the phone.
  uint32_t last_connected = time(NULL) - 1;
  if (!connected && last_connected > (uint32_t)persist_read_int(CONNECTED_THROUGH))
    persist_write_int(CONNECTED_THROUGH, last_connected);
  reschedule();
}

static void cache_changed(uint16_t type, AppWorkerMessage *message) {
  if (type == ARM_FALLBACK) {
    uint32_t target = ((uint32_t)message->data0 << 16) | message->data1;
    if (persist_write_int(FALLBACK_TIME, target) != (int)sizeof(target)) return;
    reschedule();
    if (fallback_scheduled) app_worker_send_message(FALLBACK_ARMED, message);
    return;
  }
  if (type != CACHE_CHANGED) return;
  reschedule();
  app_worker_send_message(CACHE_ACCEPTED, message);
}

int main(void) {
  connection_service_subscribe((ConnectionHandlers){.pebble_app_connection_handler = connection_changed});
  app_worker_message_subscribe(cache_changed);
  scan(NULL);
  AppWorkerMessage ready = {0};
  app_worker_send_message(WORKER_READY, &ready);
  worker_event_loop();
  return 0;
}

#include <pebble_worker.h>
#include "../../src/c/reminder.h"

static AppTimer *timer;
static uint32_t launched_through, timer_deadline;

static void scan(void *unused) {
  uint32_t firing = timer_deadline;
  timer_deadline = 0;
  timer = NULL;
  if (connection_service_peek_pebble_app_connection()) return;
  uint32_t now = time(NULL), next = 0;
  uint32_t floor = persist_read_int(CONNECTED_THROUGH);
  bool launch = false;
  for (int i = 0; i < ROWS; i++) {
    Reminder row;
    if (persist_read_data(FIRST_ROW + i, &row, sizeof(row)) != sizeof(row) ||
        !offline_eligible(&row, floor) || row.deadline <= launched_through) continue;
    if (row.deadline <= now) {
      launch = true;
      if (row.deadline == firing) persist_write_int(OFFLINE_RING_DEADLINE, firing);
    }
    else if (!next || row.deadline < next) next = row.deadline;
  }
  if (launch) {
    launched_through = now;
    worker_launch_app();
  }
  if (next) {
    timer_deadline = next;
    timer = app_timer_register((next - now) * 1000, scan, NULL);
  }
}

static void reschedule(void) {
  if (timer) app_timer_cancel(timer);
  scan(NULL);
}

static void connection_changed(bool connected) {
  // Deadlines in the preceding connected interval belong to the phone.
  if (!connected) persist_write_int(CONNECTED_THROUGH, time(NULL) - 1);
  reschedule();
}

static void cache_changed(uint16_t type, AppWorkerMessage *message) {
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

#pragma once
#include <stdbool.h>
#include <stdint.h>

// One persistent record per (occurrence, original reminder deadline).
enum { EMPTY, PENDING, SNOOZED, HANDLED, QUEUED, QUEUED_SNOOZE, OFFLINE_CACHE };
enum { WORKER_READY = 1, CACHE_CHANGED, CACHE_ACCEPTED, ARM_FALLBACK, FALLBACK_ARMED };
enum { CACHE_ROWS = 24, ROWS = CACHE_ROWS + 8, FIRST_ROW = 100, WAKE_ID = 10, SETTINGS = 11, CONNECTED_THROUGH = 12, OFFLINE_RING_DEADLINE = 13, FALLBACK_TIME = 16 };
typedef struct {
  uint32_t occurrence, deadline, due, state;
  char title[64];
  uint32_t start, all_day, end, color;
} Reminder;

static inline bool reusable(const Reminder *r, uint32_t now) {
  return r->state == EMPTY || (r->state == HANDLED && now > r->deadline && now - r->deadline > 604800);
}

static inline unsigned cache_capacity(Reminder rows[ROWS], uint32_t now) {
  unsigned capacity = 0;
  for (int i = 0; i < CACHE_ROWS; i++) {
    if (reusable(&rows[i], now) || (rows[i].state == OFFLINE_CACHE && rows[i].deadline > now)) capacity++;
  }
  return capacity;
}

static inline int admission_slot(Reminder rows[ROWS], uint32_t occ, uint32_t deadline, uint32_t now, bool live) {
  int slot = -1, latest = -1;
  for (int i = 0; i < ROWS; i++) {
    if (rows[i].occurrence == occ && rows[i].deadline == deadline && rows[i].state) {
      slot = i;
      break;
    }
    if (!live && i >= CACHE_ROWS) continue;
    if (live && rows[i].state == OFFLINE_CACHE && rows[i].deadline > now &&
        (latest < 0 || rows[i].deadline > rows[latest].deadline)) latest = i;
    if (slot < 0 && (reusable(&rows[i], now) || (rows[i].state == HANDLED &&
        occ == UINT32_MAX && rows[i].occurrence == occ && deadline > rows[i].deadline))) slot = i;
  }
  return slot >= 0 ? slot : latest;
}

static inline bool pending(const Reminder *r) {
  return r->state == PENDING || r->state == OFFLINE_CACHE;
}

// The worker records the last connected interval before offline fallback begins.
static inline bool offline_eligible(const Reminder *r, uint32_t connected_through) {
  return r->state == OFFLINE_CACHE && r->deadline > connected_through;
}

static inline void authorize_ring(Reminder *r, uint32_t now) {
  if (pending(r)) {
    r->state = QUEUED;
    r->due = now;
  }
}

static inline bool cancel_pending(Reminder *r, bool ringing) {
  if (ringing || (!pending(r) && r->state != QUEUED)) return false;
  r->state = EMPTY;
  return true;
}

static inline void apply_deadline(Reminder *r, uint32_t occ, uint32_t deadline) {
  if (r->state && r->occurrence == occ && r->deadline == deadline) return;
  *r = (Reminder){.occurrence = occ, .deadline = deadline, .due = deadline, .state = PENDING};
}

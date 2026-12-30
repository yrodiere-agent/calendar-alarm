#pragma once
#include <stdbool.h>
#include <stdint.h>

// One persistent record per (occurrence, original reminder deadline).
enum { EMPTY, PENDING, SNOOZED, HANDLED, QUEUED, QUEUED_SNOOZE, OFFLINE_CACHE };
enum { ROWS = 24, FIRST_ROW = 100, WAKE_ID = 10, SETTINGS = 11 };
typedef struct {
  uint32_t occurrence, deadline, due, state;
  char title[64];
  uint32_t start, all_day;
} Reminder;

static inline int reminder_slot(Reminder rows[ROWS], uint32_t occ, uint32_t deadline, uint32_t now) {
  int slot = -1;
  for (int i = 0; i < ROWS; i++) {
    if (rows[i].occurrence == occ && rows[i].deadline == deadline && rows[i].state) {
      slot = i;
      break;
    }
    if (slot < 0 && (!rows[i].state || (rows[i].state == HANDLED &&
        ((occ == UINT32_MAX && rows[i].occurrence == occ && deadline > rows[i].deadline) ||
         (now > rows[i].deadline && now - rows[i].deadline > 604800))))) slot = i;
  }
  return slot;
}

static inline bool pending(const Reminder *r) {
  return r->state == PENDING || r->state == OFFLINE_CACHE;
}

static inline bool waiting_for_phone(const Reminder *r, uint32_t now, bool connected) {
  return r->state == OFFLINE_CACHE && r->due <= now && connected;
}

static inline bool cancel_pending(Reminder *r, bool ringing) {
  if (ringing || (!pending(r) && r->state != QUEUED)) return false;
  r->state = EMPTY;
  return true;
}

static inline void apply_deadline(Reminder *r, uint32_t occ, uint32_t deadline) {
  if (r->state && r->occurrence == occ && r->deadline == deadline) return;
  *r = (Reminder){occ, deadline, deadline, PENDING, "", 0, 0};
}

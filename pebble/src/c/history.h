#pragma once
#include <stdbool.h>
#include <stdint.h>

// A handled reminder supersedes all earlier deadlines for its occurrence.
typedef struct {
  uint32_t occurrence, deadline;
} Handled;

enum { HISTORY_PAGES = 4, HANDLED_PER_PAGE = 32, HISTORY_SIZE = HISTORY_PAGES * HANDLED_PER_PAGE };

static inline int history_slot(const Handled history[HISTORY_SIZE], uint32_t occurrence, uint32_t now) {
  int available = -1;
  for (int i = 0; i < HISTORY_SIZE; i++) {
    if (history[i].occurrence == occurrence) return i;
    if (available < 0 && (!history[i].occurrence ||
        (now > history[i].deadline && now - history[i].deadline > 604800))) available = i;
  }
  return available;
}

static inline bool already_handled(const Handled history[HISTORY_SIZE], uint32_t occurrence, uint32_t deadline) {
  for (int i = 0; i < HISTORY_SIZE; i++)
    if (history[i].occurrence == occurrence && history[i].deadline >= deadline) return true;
  return false;
}

#include <assert.h>
#include "../pebble/src/c/reminder.h"
#include "../pebble/src/c/history.h"

int main(void) {
  Reminder rows[ROWS] = {0};
  uint32_t now = 1000000, deadline = now + 60;
  int i = admission_slot(rows, 42, deadline, now, false);
  assert(i >= 0);
  Reminder *r = &rows[i];
  apply_deadline(r, 42, deadline);
  assert(r->due == deadline && r->state == PENDING);
  r->state = OFFLINE_CACHE;
  // A connected interval covered this cancelled deadline. A later offline wake
  // may only launch for the newer entry, even though the old row is still cached.
  assert(!offline_eligible(r, deadline + 60));
  Reminder later = {.state = OFFLINE_CACHE, .deadline = deadline + 120};
  assert(offline_eligible(&later, deadline + 60));
  // A phone-authorized live ring survives transport delay even with zero catch-up.
  authorize_ring(&later, later.deadline + 2);
  assert(later.state == QUEUED && later.due == later.deadline + 2);
  later.state = HANDLED;
  authorize_ring(&later, later.deadline + 5);
  assert(later.state == HANDLED);
  assert(cancel_pending(r, false));
  assert(r->state == EMPTY);
  apply_deadline(r, 42, deadline);
  r->state = QUEUED;
  assert(!cancel_pending(r, true));
  r->state = SNOOZED;
  r->due += 600;
  apply_deadline(r, 42, deadline);
  assert(r->state == SNOOZED && r->due == deadline + 600);
  assert(!cancel_pending(r, false));
  r->state = HANDLED;
  assert(admission_slot(rows, 42, deadline, deadline + 1, false) == i);
  apply_deadline(r, 42, deadline);
  assert(r->state == HANDLED);
  assert(admission_slot(rows, 42, deadline + 60, deadline, false) != i);
  assert(admission_slot(rows, 43, deadline + 604802, deadline + 604801, false) == i);
  for (int j = 0; j < CACHE_ROWS; j++) rows[j] = (Reminder){.state = SNOOZED};
  assert(admission_slot(rows, 77, deadline, now, false) == -1);
  assert(admission_slot(rows, 77, deadline, now, true) == CACHE_ROWS);
  assert(cache_capacity(rows, now) == 0);
  rows[0] = (Reminder){.state = OFFLINE_CACHE, .deadline = deadline};
  assert(cache_capacity(rows, now) == 1);
  for (int j = 0; j < ROWS; j++) {
    rows[j] = (Reminder){.occurrence = j + 1, .deadline = deadline + CACHE_ROWS - j,
                         .state = j < CACHE_ROWS ? OFFLINE_CACHE : SNOOZED};
  }
  assert(admission_slot(rows, 77, now, now, true) == 0);
  assert(admission_slot(rows, 77, now, now, false) == -1);
  assert(admission_slot(rows, 2, rows[1].deadline, now, true) == 1);
  Handled history[HISTORY_SIZE] = {{42, deadline}};
  assert(already_handled(history, 42, deadline));
  assert(already_handled(history, 42, deadline - 1));
  assert(!already_handled(history, 42, deadline + 1));
  assert(!already_handled(history, 43, deadline));
  assert(history_slot(history, 42, now) == 0);
  assert(history_slot(history, 43, now) == 1);
  assert(history_slot(history, 43, deadline + 604801) == 0);
}

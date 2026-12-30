#include <assert.h>
#include "../pebble/src/c/reminder.h"

int main(void) {
  Reminder rows[ROWS] = {0};
  uint32_t now = 1000000, deadline = now + 60;
  int i = reminder_slot(rows, 42, deadline, now);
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
  assert(reminder_slot(rows, 42, deadline, deadline + 1) == i);
  apply_deadline(r, 42, deadline);
  assert(r->state == HANDLED);
  assert(reminder_slot(rows, 42, deadline + 60, deadline) != i);
  assert(reminder_slot(rows, 43, deadline + 604802, deadline + 604801) == i);
}

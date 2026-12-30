#include <assert.h>
#include "../src/c/reminder.h"

int main(void) {
  Reminder rows[ROWS] = {0};
  uint32_t now = 1000000, deadline = now + 60;
  int i = reminder_slot(rows, 42, deadline, now);
  assert(i >= 0);
  Reminder *r = &rows[i];
  apply_deadline(r, 42, deadline);
  assert(r->due == deadline && r->state == PENDING);
  r->state = OFFLINE_CACHE;
  assert(!waiting_for_phone(r, deadline - 1, true));
  assert(waiting_for_phone(r, deadline, true));
  assert(!waiting_for_phone(r, deadline, false));
  assert(cancel_pending(r, false));
  assert(r->state == EMPTY);
  apply_deadline(r, 42, deadline);
  r->state = QUEUED;
  assert(!cancel_pending(r, true));
  r->state = SNOOZED;
  r->due += 600;
  assert(!waiting_for_phone(r, r->due, true));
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

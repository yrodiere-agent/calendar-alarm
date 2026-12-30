#include <pebble.h>

int main(void) {
  Window *window = window_create();
  TextLayer *label = text_layer_create(layer_get_bounds(window_get_root_layer(window)));
  text_layer_set_text(label, "Foreground acceptance test");
  layer_add_child(window_get_root_layer(window), text_layer_get_layer(label));
  window_stack_push(window, false);
  app_event_loop();
  text_layer_destroy(label);
  window_destroy(window);
}

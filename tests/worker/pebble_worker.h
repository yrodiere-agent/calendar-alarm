// Minimal SDK surface exercised by the background cache worker.
#pragma once
#include <stdbool.h>
#include <stdint.h>
#include <time.h>

typedef struct AppTimer AppTimer;
typedef struct { uint16_t data0, data1, data2; } AppWorkerMessage;
typedef struct { void (*pebble_app_connection_handler)(bool); } ConnectionHandlers;
bool connection_service_peek_pebble_app_connection(void);
void connection_service_subscribe(ConnectionHandlers handlers);
void app_worker_message_subscribe(void (*callback)(uint16_t, AppWorkerMessage *));
void app_worker_send_message(uint8_t type, AppWorkerMessage *message);
int32_t persist_read_int(uint32_t key);
int persist_write_int(uint32_t key, int32_t value);
int persist_read_data(uint32_t key, void *buffer, size_t size);
AppTimer *app_timer_register(uint32_t ms, void (*callback)(void *), void *data);
void app_timer_cancel(AppTimer *timer);
void worker_launch_app(void);
void worker_event_loop(void);

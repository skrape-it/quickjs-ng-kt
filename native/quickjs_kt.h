#pragma once
#include <stdint.h>

typedef struct QktRealm QktRealm;
uintptr_t qkt_thread(void);
const char *qkt_version(void);
QktRealm *qkt_open(void);
void qkt_close(QktRealm *realm);
int qkt_eval(QktRealm *realm, const int8_t *script, int length);
const int8_t *qkt_result(QktRealm *realm);
int qkt_size(QktRealm *realm);

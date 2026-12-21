#include <stdint.h>
#include <string.h>

// The Kotlin application and the reactor have separate linear memories.
// Transfer little-endian words, keeping the final partial word in bounds.
uint64_t qkt_read(const void *src, unsigned size) {
    uint64_t word = 0;
    if (size <= sizeof(word)) memcpy(&word, src, size);
    return word;
}

void qkt_write(void *dst, uint64_t word, unsigned size) {
    if (size <= sizeof(word)) memcpy(dst, &word, size);
}

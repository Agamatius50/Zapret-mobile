/* Android adaptation of Flowseal 2.0.0 general.bat, using connected UDP only. */
#ifndef HEV_UDP_PROFILE_H
#define HEV_UDP_PROFILE_H

#include <stdint.h>
#include <stddef.h>
#include <string.h>
#include <arpa/inet.h>
#include <sys/socket.h>
#include "udp-data.h"

static int
public_v4 (const uint8_t *ip)
{
    return ip[0] != 0 && ip[0] != 10 && ip[0] != 127 && ip[0] < 224 &&
           !(ip[0] == 100 && (ip[1] & 192) == 64) &&
           !(ip[0] == 169 && ip[1] == 254) &&
           !(ip[0] == 172 && (ip[1] & 240) == 16) &&
           !(ip[0] == 192 && ip[1] == 168);
}

static int
public_peer (const struct sockaddr_storage *addr)
{
    if (addr->ss_family == AF_INET) {
        const struct sockaddr_in *v4 = (const struct sockaddr_in *)addr;
        return public_v4 ((const uint8_t *)&v4->sin_addr);
    }
    if (addr->ss_family == AF_INET6) {
        const struct in6_addr *ip = &((const struct sockaddr_in6 *)addr)->sin6_addr;
        if (IN6_IS_ADDR_V4MAPPED (ip)) return public_v4 (ip->s6_addr + 12);
        return (ip->s6_addr[0] & 0xe0) == 0x20;
    }
    return 0;
}

/* Return only a fixed-size bundled sample. No payload from the application
 * is copied to another destination or used to construct the sample. */
static const uint8_t *
udp_sample (int profiles, unsigned int port, const uint8_t *p, size_t n)
{
    if ((profiles & 1) && port == 443 && n >= 1200) {
        unsigned int type = p[0] & 0xf0;
        int v1 = type == 0xc0 && !memcmp (p + 1, "\x00\x00\x00\x01", 4);
        int v2 = type == 0xd0 && !memcmp (p + 1, "\x6b\x33\x43\xcf", 4);
        if ((v1 || v2) && p[5] >= 8 && p[5] <= 20 && p[6 + p[5]] <= 20)
            return quic_sample;
    }
    if ((profiles & 2) && ((port >= 19294 && port <= 19344) ||
                           (port >= 50000 && port <= 50100))) {
        int discovery = n == 74 && !memcmp (p, "\x00\x01\x00\x46", 4);
        int stun = n >= 20 && n % 4 == 0 && !p[0] && p[1] == 1 &&
                   (((size_t)p[2] << 8) | p[3]) == n - 20 &&
                   !memcmp (p + 4, "\x21\x12\xa4\x42", 4);
        if (discovery || stun) return voice_sample;
    }
    return NULL;
}

static void
udp_profile_first (int fd, int profiles, unsigned int port, const uint8_t *data,
                   size_t len)
{
    const uint8_t *sample = udp_sample (profiles, port, data, len);
    struct sockaddr_storage peer = { 0 };
    socklen_t size = sizeof (peer);
    if (!sample || getpeername (fd, (struct sockaddr *)&peer, &size) ||
        !public_peer (&peer))
        return;

    /* Only once, to the existing peer. Never retry or delay the real packet. */
    (void)send (fd, sample, sizeof (quic_sample), MSG_DONTWAIT);
}
#endif

/*
 ============================================================================
 Name        : hev-socks5-session-udp.c
 Author      : hev <r@hev.cc>
 Copyright   : Copyright (c) 2017 - 2023 hev
 Description : Socks5 Session UDP
 ============================================================================
 */

#include <errno.h>
#include <string.h>

#include <lwip/udp.h>

#include <hev-task.h>
#include <hev-task-io.h>
#include <hev-task-io-socket.h>
#include <hev-task-mutex.h>
#include <hev-memory-allocator.h>
#include <hev-socks5-udp.h>
#include <hev-socks5-misc.h>

#include "hev-utils.h"
#include "hev-config.h"
#include "hev-logger.h"
#include "hev-tunnel.h"
#include "hev-compiler.h"
#include "hev-config-const.h"
#include "hev-socks5-tunnel.h"

#include "hev-socks5-session-udp.h"
#if defined(ANDROID) || defined(ZM_TEST_UDP)
#include "hev-udp-profile.h"
#endif

typedef struct _HevSocks5UDPFrame HevSocks5UDPFrame;

struct _HevSocks5UDPFrame
{
    HevListNode node;
    struct pbuf *data;
    HevSocks5Addr addr;
};

/* ZMobile has no UDP control socket. */
static int udp_check_ctrl (HevSocks5 *self) { return self->timeout ? 0 : -1; }

static int
task_io_yielder (HevTaskYieldType type, void *data)
{
    HevSocks5 *self = data;
    HevListNode *node;
    int res;

    if (udp_check_ctrl (self) < 0)
        return -1;

    res = hev_socks5_task_io_yielder (type, data);
    node = hev_socks5_session_get_node (HEV_SOCKS5_SESSION (self));
    hev_socks5_tunnel_update_session (node);

    return res;
}

static void
hev_socks5_session_udp_update (HevSocks5SessionUDP *self, int replied)
{
    int timeout;

    if (self->established)
        return;

    self->replied |= replied;
    if (!self->replied || ((int)(hev_time_ms () - self->stream_ts) < 0))
        return;

    self->established = 1;
    timeout = hev_config_get_misc_udp_read_write_timeout ();
    hev_socks5_set_timeout (HEV_SOCKS5 (self), timeout);
}

static int
hev_socks5_session_udp_fwd_f (HevSocks5SessionUDP *self)
{
    if (!self->frames) return 0;
    HevListNode *node = hev_list_first (&self->frame_list);
    HevSocks5UDPFrame *frame = container_of (node, HevSocks5UDPFrame, node);
    struct pbuf *p = frame->data;
#if defined(ANDROID) || defined(ZM_TEST_UDP)
    if (!self->first_sent) {
        self->first_sent = 1;
        HevConfigServer *srv = hev_config_get_socks5_server ();
        int profiles = srv->udp_profiles & (srv->prefer_tcp ? 2 : 3);
        if (profiles)
            udp_profile_first (self->base.fd, profiles, self->pcb->local_port,
                               p->payload, p->len);
    }
#endif
    int n = send (self->base.fd, p->payload, p->len, MSG_DONTWAIT);
    if (n < 0 && errno == EAGAIN) return 0;
    hev_list_del (&self->frame_list, node);
    pbuf_free (p);
    hev_free (frame);
    self->frames--;
    hev_socks5_session_udp_update (self, 0);
    return 1;
}

static int
hev_socks5_session_udp_fwd_b (HevSocks5SessionUDP *self, char *buf,
                              unsigned int size, unsigned int num)
{
    ssize_t n = recv (self->base.fd, buf, size, MSG_DONTWAIT | MSG_TRUNC);
    if (n < 0) return errno == EAGAIN ? 0 : -1;
    if (n > size) return 1;
    hev_socks5_session_udp_update (self, 1);
    struct pbuf *b = pbuf_alloc_reference (buf, n, PBUF_REF);
    if (!b) return -1;
    hev_task_mutex_lock (self->mutex);
    udp_send (self->pcb, b);
    hev_task_mutex_unlock (self->mutex);
    pbuf_free (b);
    return 1;
}

static void
udp_recv_handler (void *arg, struct udp_pcb *pcb, struct pbuf *p,
                  const ip_addr_t *addr, u16_t port)
{
    HevSocks5SessionUDP *self = arg;
    HevSocks5UDPFrame *frame;
    HevSocks5Addr saddr;
    int alen, res;

    if (!p) {
        hev_socks5_session_terminate (HEV_SOCKS5_SESSION (self));
        return;
    }

    if (self->frames > UDP_POOL_SIZE) {
        pbuf_free (p);
        return;
    }

    /* Reassembled datagrams are chained, the payload must be contiguous. */
    if (p->next) {
        struct pbuf *q = pbuf_clone (PBUF_RAW, PBUF_RAM, p);
        pbuf_free (p);
        if (!q)
            return;
        p = q;
    }

    res = hev_socks5_addr_from_lwip (&saddr, &pcb->local_ip, pcb->local_port);
    if (res < 0) {
        pbuf_free (p);
        return;
    }

    alen = hev_socks5_addr_len (&saddr);
    frame = hev_malloc (offsetof (HevSocks5UDPFrame, addr) + alen);
    if (!frame) {
        pbuf_free (p);
        return;
    }

    frame->data = p;
    memset (&frame->node, 0, sizeof (frame->node));
    memcpy (&frame->addr, &saddr, alen);

    if (saddr.atype == HEV_SOCKS5_ADDR_TYPE_NAME) {
        self->addr = ip_2_ip4 (&pcb->local_ip)->addr;
        self->port = pcb->local_port;
    }

    self->frames++;
    hev_list_add_tail (&self->frame_list, &frame->node);
    hev_task_wakeup (self->data.task);
}

HevSocks5SessionUDP *
hev_socks5_session_udp_new (struct udp_pcb *pcb, HevTaskMutex *mutex)
{
    HevSocks5SessionUDP *self;
    int res;

    self = hev_malloc0 (sizeof (HevSocks5SessionUDP));
    if (!self)
        return NULL;

    res = hev_socks5_session_udp_construct (self, pcb, mutex);
    if (res < 0) {
        hev_free (self);
        return NULL;
    }

    LOG_D ("%p socks5 session udp new", self);

    return self;
}

static uint16_t
hev_socks5_addr_get_port (const HevSocks5Addr *addr)
{
    uint16_t port = 0;

    switch (addr->atype) {
    case HEV_SOCKS5_ADDR_TYPE_IPV4:
        port = addr->ipv4.port;
        break;
    case HEV_SOCKS5_ADDR_TYPE_IPV6:
        port = addr->ipv6.port;
        break;
    case HEV_SOCKS5_ADDR_TYPE_NAME:
        memcpy (&port, addr->domain.addr + addr->domain.len, 2);
    }

    return port;
}

static int
hev_socks5_session_udp_set_upstream_addr (HevSocks5Client *base,
                                          HevSocks5Addr *addr)
{
    HevConfigServer *srv = hev_config_get_socks5_server ();
    HevSocks5ClientClass *ckptr;

    if (srv->udp_in_udp && srv->udp_addr[0]) {
        uint16_t port = hev_socks5_addr_get_port (addr);
        hev_socks5_addr_from_name (addr, srv->udp_addr, port);
    }

    ckptr = HEV_SOCKS5_CLIENT_CLASS (HEV_SOCKS5_CLIENT_UDP_TYPE);
    return ckptr->set_upstream_addr (base, addr);
}

/*
 * Returns -1 when the session is done, 0 when it is idle.
 */
static __attribute__ ((noinline)) int
udp_splice_active (HevSocks5SessionUDP *self, unsigned int size,
                   unsigned int num, int *res_f, int *res_b)
{
    char *buf = alloca (size * num);

    for (;;) {
        HevTaskYieldType type;

        if (*res_f >= 0)
            *res_f = hev_socks5_session_udp_fwd_f (self);
        if (*res_b >= 0)
            *res_b = hev_socks5_session_udp_fwd_b (self, buf, size, num);

        if (*res_f < 0 || *res_b < 0) return -1;
        if (*res_f > 0 || *res_b > 0)
            type = HEV_TASK_YIELD;
        else if ((*res_f & *res_b) == 0)
            type = HEV_TASK_WAITIO;
        else
            break;

        /* Nothing in flight, leave the frame to let the stack be released. */
        if (type == HEV_TASK_WAITIO)
            return 0;

        if (task_io_yielder (type, self))
            break;
    }

    return -1;
}

/*
 * Whether udp_splice_active has work, checked without entering it: its frames
 * lie below the buffer and would touch the released stack. The control
 * connection is checked before each wait.
 */
static int
udp_splice_pending (HevSocks5SessionUDP *self, int fd, int res_f, int res_b)
{
    if ((res_f >= 0) && (self->frames > 0))
        return 1;

    if ((res_b >= 0) && hev_socks5_session_readable (fd))
        return 1;

    return 0;
}

static void
hev_socks5_session_udp_splice (HevSocks5Session *base)
{
    HevSocks5SessionUDP *self = HEV_SOCKS5_SESSION_UDP (base);
    HevTask *task = hev_task_self ();
    int res_f = 1, res_b = 1;
    int released = 0;
    unsigned int size;
    int timeout;
    int num;
    int fd;

    LOG_D ("%p socks5 session udp splice", self);

    /* Datagrams plus room for the socks5 header. */
    size = 8192;
    num = 1;
    HevSocks5Addr peer;
    if (hev_socks5_addr_from_lwip (&peer, &self->pcb->local_ip, self->pcb->local_port) < 0)
        return;
    if (hev_socks5_session_udp_set_upstream_addr (HEV_SOCKS5_CLIENT (self), &peer) < 0)
        return;
    hev_socks5_set_timeout (HEV_SOCKS5 (self), hev_config_get_misc_udp_read_write_timeout ());

    timeout = hev_config_get_misc_udp_new_timeout ();
    if (timeout < hev_config_get_misc_udp_read_write_timeout ())
        hev_socks5_set_timeout (HEV_SOCKS5 (self), timeout);
    else
        self->established = 1;
    self->stream_ts = hev_time_ms () + UDP_STREAM_TIME;

    fd = hev_socks5_udp_get_fd (HEV_SOCKS5_UDP (self));
    if (hev_task_mod_fd (task, fd, POLLIN | POLLOUT) < 0)
        hev_task_add_fd (task, fd, POLLIN | POLLOUT);

    for (;;) {
        if (!released || udp_splice_pending (self, fd, res_f, res_b)) {
            if (udp_splice_active (self, size, num, &res_f, &res_b) < 0)
                break;
            released = 0;
        }

        if (udp_check_ctrl (HEV_SOCKS5 (self)) < 0)
            break;
        released = hev_socks5_session_idle_wait (base, released);
        if (released < 0)
            break;
    }
}

static HevTask *
hev_socks5_session_udp_get_task (HevSocks5Session *base)
{
    HevSocks5SessionUDP *self = HEV_SOCKS5_SESSION_UDP (base);

    return self->data.task;
}

static void
hev_socks5_session_udp_set_task (HevSocks5Session *base, HevTask *task)
{
    HevSocks5SessionUDP *self = HEV_SOCKS5_SESSION_UDP (base);

    self->data.task = task;
}

static HevListNode *
hev_socks5_session_udp_get_node (HevSocks5Session *base)
{
    HevSocks5SessionUDP *self = HEV_SOCKS5_SESSION_UDP (base);

    return &self->data.node;
}

int
hev_socks5_session_udp_construct (HevSocks5SessionUDP *self,
                                  struct udp_pcb *pcb, HevTaskMutex *mutex)
{
    HevConfigServer *srv = hev_config_get_socks5_server ();
    int type;
    int res;

    if (srv->udp_in_udp)
        type = HEV_SOCKS5_TYPE_UDP_IN_UDP;
    else
        type = HEV_SOCKS5_TYPE_UDP_IN_TCP;

    res = hev_socks5_client_udp_construct (&self->base, type);
    if (res < 0)
        return -1;

    LOG_D ("%p socks5 session udp construct", self);

    HEV_OBJECT (self)->klass = HEV_SOCKS5_SESSION_UDP_TYPE;

    udp_recv (pcb, udp_recv_handler, self);

    self->pcb = pcb;
    self->mutex = mutex;
    self->data.self = self;

    return 0;
}

void
hev_socks5_session_udp_destruct (HevObject *base)
{
    HevSocks5SessionUDP *self = HEV_SOCKS5_SESSION_UDP (base);
    HevListNode *node;

    LOG_D ("%p socks5 session udp destruct", self);

    node = hev_list_first (&self->frame_list);
    while (node) {
        HevSocks5UDPFrame *frame;

        frame = container_of (node, HevSocks5UDPFrame, node);
        node = hev_list_node_next (node);
        pbuf_free (frame->data);
        hev_free (frame);
    }

    hev_task_mutex_lock (self->mutex);
    if (self->pcb) {
        udp_recv (self->pcb, NULL, NULL);
        udp_remove (self->pcb);
    }
    hev_task_mutex_unlock (self->mutex);

    HEV_SOCKS5_CLIENT_UDP_TYPE->destruct (base);
}

static void *
hev_socks5_session_udp_iface (HevObject *base, void *type)
{
    if (type == HEV_SOCKS5_SESSION_TYPE) {
        HevSocks5SessionUDPClass *klass = HEV_OBJECT_GET_CLASS (base);
        return &klass->session;
    }

    return HEV_SOCKS5_CLIENT_UDP_TYPE->iface (base, type);
}

HevObjectClass *
hev_socks5_session_udp_class (void)
{
    static HevSocks5SessionUDPClass klass;
    HevSocks5SessionUDPClass *kptr = &klass;
    HevObjectClass *okptr = HEV_OBJECT_CLASS (kptr);

    if (!okptr->name) {
        HevSocks5Class *skptr;
        HevSocks5ClientClass *ckptr;
        HevSocks5SessionIface *siptr;
        void *ptr;

        ptr = HEV_SOCKS5_CLIENT_UDP_TYPE;
        memcpy (kptr, ptr, sizeof (HevSocks5ClientUDPClass));

        okptr->name = "HevSocks5SessionUDP";
        okptr->destruct = hev_socks5_session_udp_destruct;
        okptr->iface = hev_socks5_session_udp_iface;

        skptr = HEV_SOCKS5_CLASS (kptr);
        skptr->binder = hev_socks5_session_bind;

        ckptr = HEV_SOCKS5_CLIENT_CLASS (kptr);
        ckptr->set_upstream_addr = hev_socks5_session_udp_set_upstream_addr;

        siptr = &kptr->session;
        siptr->splicer = hev_socks5_session_udp_splice;
        siptr->get_task = hev_socks5_session_udp_get_task;
        siptr->set_task = hev_socks5_session_udp_set_task;
        siptr->get_node = hev_socks5_session_udp_get_node;
    }

    return okptr;
}

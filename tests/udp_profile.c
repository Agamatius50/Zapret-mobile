/* No external network: a socket pair receives the sample, peer lookup is simulated. */
#include <assert.h>
#include <arpa/inet.h>
#include <sys/socket.h>
#include <string.h>
#include <unistd.h>
static const char *test_address;
static int peer_for_test(int fd, struct sockaddr *out, socklen_t *len) {
    (void)fd; (void)len;
    if (strchr(test_address, ':')) {
        struct sockaddr_in6 *s=(struct sockaddr_in6 *)out;
        s->sin6_family=AF_INET6;
        return inet_pton(AF_INET6,test_address,&s->sin6_addr)==1 ? 0 : -1;
    }
    struct sockaddr_in *s=(struct sockaddr_in *)out;
    s->sin_family=AF_INET;
    return inet_pton(AF_INET,test_address,&s->sin_addr)==1 ? 0 : -1;
}
#define getpeername peer_for_test
#include "hev-udp-profile.h"
int main(void) {
    const uint8_t discovery[74]={0,1,0,70};
    const uint8_t stun[20]={0,1,0,0,0x21,0x12,0xa4,0x42};
    const uint8_t invalid[1200]={0};
    uint8_t v2[1200]={0xd0,0x6b,0x33,0x43,0xcf,8};
    assert(udp_sample(1,443,v2,sizeof(v2))==quic_sample);
    assert(!udp_sample(1,443,v2,1199));
    assert(!udp_sample(1,443,invalid,sizeof(invalid)));
    assert(!udp_sample(0,443,quic_sample,1200));
    assert(!udp_sample(2,443,quic_sample,1200));
    assert(!udp_sample(1,50000,stun,sizeof(stun)));
    for(int port=0;port<65536;port++){
        int voice=(port>=19294 && port<=19344)||(port>=50000 && port<=50100);
        assert(udp_sample(3,port,stun,20)==(voice ? voice_sample : NULL));
        assert(udp_sample(3,port,discovery,74)==(voice ? voice_sample : NULL));
        assert(udp_sample(3,port,quic_sample,1200)==(port==443 ? quic_sample : NULL));
        assert(!udp_sample(3,port,stun,19));
    }
    const char *private_ips[]={"127.0.0.1","0.0.0.0","10.0.2.2","100.65.1.1","169.254.0.1",
        "172.31.0.1","192.168.10.1","224.0.0.1","255.255.255.255","::1","fc00::1","fe80::2","::ffff:127.0.0.1"};
    int fds[2];
    uint8_t buf[1300];
    assert(socketpair(AF_UNIX,SOCK_DGRAM,0,fds)==0);
    for(size_t i=0;i<sizeof(private_ips)/sizeof(*private_ips);i++){
        test_address=private_ips[i];
        udp_profile_first(fds[0],3,443,quic_sample,1200);
        assert(recv(fds[1],buf,sizeof(buf),MSG_DONTWAIT)<0);
    }
    test_address="192.0.2.1";
    udp_profile_first(fds[0],1,443,v2,sizeof(v2));
    assert(recv(fds[1],buf,sizeof(buf),MSG_DONTWAIT)==1200 && !memcmp(buf,quic_sample,1200));
    test_address="2001:db8::1";
    udp_profile_first(fds[0],2,50001,stun,sizeof(stun));
    assert(recv(fds[1],buf,sizeof(buf),MSG_DONTWAIT)==1200 && !memcmp(buf,voice_sample,1200));
    assert(recv(fds[1],buf,sizeof(buf),MSG_DONTWAIT)<0);
    close(fds[0]); close(fds[1]);
}

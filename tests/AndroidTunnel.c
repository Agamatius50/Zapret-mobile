/* A synthetic TUN + a local UDP peer. Runs on the emulator without root. */
#include "../native/hev/src/hev-main.h"
#include <arpa/inet.h>
#include <stdio.h>
#include <stdlib.h>
#include <pthread.h>
#include <errno.h>
#include <sys/socket.h>
#include <poll.h>
#include <unistd.h>
#include <string.h>
#include <assert.h>
static int pairfd[2];
static int mode;
static void *run(void *arg) {
    char config[600];
    int len=snprintf(config,sizeof(config),
        "tunnel:\n  mtu: 1500\nsocks5:\n  port: 20808\n  address: 127.0.0.1\n  username: z\n  password: 'testing'\n  udp: udp\n  prefer-tcp: %d\nmisc:\n  task-stack-size: 86016\n  max-session-count: 380\n  log-file: null\n",mode);
    int rc=hev_socks5_tunnel_main_from_str((unsigned char*)config,len,pairfd[1]);
    assert(rc==0);
    return NULL;
}
static int readable(int fd,int ms){
    struct pollfd p={fd,POLLIN,0};return poll(&p,1,ms)>0;
}
int main(void) {
    setbuf(stdout,NULL);
    for(int pass=0;pass<3;pass++){
        mode=pass%2;
        assert(socketpair(AF_UNIX,SOCK_DGRAM,0,pairfd)==0);
        pthread_t th;
        assert(pthread_create(&th,NULL,run,NULL)==0);
        usleep(300000);
        for(int p=0;p<3;p++){
            int fd=socket(AF_INET,SOCK_DGRAM,0);
            struct sockaddr_in addr={.sin_family=AF_INET,.sin_port=htons(p==1?443:0)};
            inet_pton(AF_INET,"127.0.0.2",&addr.sin_addr);
            int ret=bind(fd,(void*)&addr,sizeof(addr));
            if(ret && p==1 && errno==EACCES){puts("No permission to bind port 443");close(fd);continue;}
            assert(ret==0);
            socklen_t slen=sizeof(addr);
            assert(getsockname(fd,(void*)&addr,&slen)==0);
            unsigned char ip[33]={69,0,0,33,0,1,0,0,64,17,0,0,10,77,0,1,127,0,0,2,188,140,0,0,0,13,0,0,'h','e','l','l','o'};
            memcpy(ip+22,&addr.sin_port,2);
            unsigned char out[4096];
            for(int i=0;i<2;i++){
                assert(send(pairfd[0],ip,sizeof(ip),0)==sizeof(ip));
                if(p==1 && mode){
                    assert(!readable(fd,500));
                    continue;
                }
                assert(readable(fd,4000));
                assert(recvfrom(fd,out,sizeof(out),0,(void*)&addr,&slen)==5 && !memcmp(out,"hello",5));
                assert(sendto(fd,"world",5,0,(void*)&addr,slen)==5);
                assert(readable(pairfd[0],4000));
                int len=recv(pairfd[0],out,sizeof(out),0);
                assert(len==33 && !memcmp(out+28,"world",5));
            }
            close(fd);
        }
        hev_socks5_tunnel_quit();
        pthread_join(th,NULL);
        close(pairfd[0]);close(pairfd[1]);
        printf("Cycle %d, prefer-tcp=%d passed\n",pass+1,mode);
    }
    return 0;
}

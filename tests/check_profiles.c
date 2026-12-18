/* Isolated parser test. Reads one ClientHello from stdin, no network requests. */
#define main tpws_unused_entry
#include "../native/tpws/tpws.c"
#undef main
int main(int argc,char **argv){
    parse_params(argc,argv);
    struct sockaddr_in dst={.sin_family=AF_INET,.sin_port=htons(atoi(getenv("TEST_PORT") ? getenv("TEST_PORT") : "443"))};
    inet_pton(AF_INET,"192.0.2.1",&dst.sin_addr);
    uint8_t segment[16384],flags=0;
    size_t offsets[MAX_SPLITS]={0};
    int count=0;
    size_t n=fread(segment,1,sizeof(segment),stdin);
    t_ctrack tr={0};
    apply_desync_profile(&tr,(struct sockaddr*)&dst);
    tamper_out(&tr,(struct sockaddr*)&dst,segment,sizeof(segment),&n,offsets,&count,&flags);
    printf("RESULT %d %zu %d\n",count,n,tr.dp ? tr.dp->n : 0);
    if(getenv("CHECK_FLAGS")){
        printf("FLAGS %u",flags);
        for(int i=0;i<count;i++)printf(" %zu",offsets[i]);
        puts("");
    }
    if(getenv("CHECK_HEX")){for(size_t i=0;i<n;i++)printf("%02x",segment[i]);puts("");}
    return 0;
}

/* Bounded one-shot libheif decoder. Receives only bytes on stdin, sends a private RGB preview on stdout. */
#include <libheif/heif.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/resource.h>
#include <unistd.h>
#include <errno.h>
#include <stddef.h>
#include <linux/audit.h>
#include <linux/filter.h>
#include <linux/seccomp.h>
#include <sys/prctl.h>
#include <sys/syscall.h>
#include <linux/sched.h>
#ifdef __GLIBC__
#include <malloc.h>
#endif

#define MAX_INPUT (8u*1024u*1024u)
#define MAX_PREVIEW 1600

static int limits(void) {
    const struct rlimit memory={768u*1024u*1024u,768u*1024u*1024u};
    const struct rlimit cpu={20,20}, file={9u*1024u*1024u,9u*1024u*1024u}, core={0,0};
    return setrlimit(RLIMIT_AS,&memory)||setrlimit(RLIMIT_CPU,&cpu)||setrlimit(RLIMIT_FSIZE,&file)||setrlimit(RLIMIT_CORE,&core);
}
static int dimensions(int w,int h) {return w>0&&h>0&&w<=10000&&h<=10000&&(uint64_t)w*h<=20000000u;}
static int write_u32(uint32_t n) {
    uint8_t bytes[4]={(uint8_t)(n>>24),(uint8_t)(n>>16),(uint8_t)(n>>8),(uint8_t)n};
    return fwrite(bytes,1,4,stdout)==4;
}
/* After loading the system codec plugins, the decoder cannot open files,
 * create sockets, exec programs, or use another process's memory. Only
 * existing standard descriptors, bounded memory, signals and threads remain.
 */
#define ALLOW(name) BPF_JUMP(BPF_JMP|BPF_JEQ|BPF_K,__NR_##name,0,1), BPF_STMT(BPF_RET|BPF_K,SECCOMP_RET_ALLOW)
#if defined(__x86_64__)
#define JZ_ARCH AUDIT_ARCH_X86_64
#elif defined(__aarch64__)
#define JZ_ARCH AUDIT_ARCH_AARCH64
#else
#error Unsupported decoder architecture
#endif
static int isolate(void){
    struct sock_filter rules[]={
        BPF_STMT(BPF_LD|BPF_W|BPF_ABS,offsetof(struct seccomp_data,arch)),
        BPF_JUMP(BPF_JMP|BPF_JEQ|BPF_K,JZ_ARCH,1,0),
        BPF_STMT(BPF_RET|BPF_K,SECCOMP_RET_KILL_PROCESS),
        BPF_STMT(BPF_LD|BPF_W|BPF_ABS,offsetof(struct seccomp_data,nr)),
#ifdef __NR_clone3
        BPF_JUMP(BPF_JMP|BPF_JEQ|BPF_K,__NR_clone3,0,1),
        BPF_STMT(BPF_RET|BPF_K,SECCOMP_RET_ERRNO|ENOSYS),
#endif
#ifdef __NR_clone
        /* glibc and codec threads may use clone; a new independent process may not. */
        BPF_JUMP(BPF_JMP|BPF_JEQ|BPF_K,__NR_clone,0,4),
        BPF_STMT(BPF_LD|BPF_W|BPF_ABS,offsetof(struct seccomp_data,args[0])),
        BPF_JUMP(BPF_JMP|BPF_JSET|BPF_K,CLONE_THREAD,0,1),
        BPF_STMT(BPF_RET|BPF_K,SECCOMP_RET_ALLOW),
        BPF_STMT(BPF_RET|BPF_K,SECCOMP_RET_ERRNO|EPERM),
#endif
#ifdef __NR_read
        ALLOW(read),
#endif
#ifdef __NR_write
        ALLOW(write),
#endif
#ifdef __NR_readv
        ALLOW(readv),
#endif
#ifdef __NR_writev
        ALLOW(writev),
#endif
#ifdef __NR_close
        ALLOW(close),
#endif
#ifdef __NR_fstat
        ALLOW(fstat),
#endif
#ifdef __NR_newfstatat
        ALLOW(newfstatat),
#endif
#ifdef __NR_lseek
        ALLOW(lseek),
#endif
#ifdef __NR_mmap
        ALLOW(mmap),
#endif
#ifdef __NR_mprotect
        ALLOW(mprotect),
#endif
#ifdef __NR_munmap
        ALLOW(munmap),
#endif
#ifdef __NR_mremap
        ALLOW(mremap),
#endif
#ifdef __NR_brk
        ALLOW(brk),
#endif
#ifdef __NR_madvise
        ALLOW(madvise),
#endif
#ifdef __NR_futex
        ALLOW(futex),
#endif
#ifdef __NR_clock_gettime
        ALLOW(clock_gettime),
#endif
#ifdef __NR_clock_nanosleep
        ALLOW(clock_nanosleep),
#endif
#ifdef __NR_nanosleep
        ALLOW(nanosleep),
#endif
#ifdef __NR_gettimeofday
        ALLOW(gettimeofday),
#endif
#ifdef __NR_getpid
        ALLOW(getpid),
#endif
#ifdef __NR_gettid
        ALLOW(gettid),
#endif
#ifdef __NR_getuid
        ALLOW(getuid),
#endif
#ifdef __NR_geteuid
        ALLOW(geteuid),
#endif
#ifdef __NR_getgid
        ALLOW(getgid),
#endif
#ifdef __NR_getegid
        ALLOW(getegid),
#endif
#ifdef __NR_sysinfo
        ALLOW(sysinfo),
#endif
#ifdef __NR_getrandom
        ALLOW(getrandom),
#endif
#ifdef __NR_sched_getaffinity
        ALLOW(sched_getaffinity),
#endif
#ifdef __NR_sched_yield
        ALLOW(sched_yield),
#endif
#ifdef __NR_set_robust_list
        ALLOW(set_robust_list),
#endif
#ifdef __NR_rseq
        ALLOW(rseq),
#endif
#ifdef __NR_rt_sigaction
        ALLOW(rt_sigaction),
#endif
#ifdef __NR_rt_sigprocmask
        ALLOW(rt_sigprocmask),
#endif
#ifdef __NR_rt_sigreturn
        ALLOW(rt_sigreturn),
#endif
#ifdef __NR_sigaltstack
        ALLOW(sigaltstack),
#endif
#ifdef __NR_restart_syscall
        ALLOW(restart_syscall),
#endif
#ifdef __NR_exit
        ALLOW(exit),
#endif
#ifdef __NR_exit_group
        ALLOW(exit_group),
#endif
#ifdef __NR_getrlimit
        ALLOW(getrlimit),
#endif
#ifdef __NR_fcntl
        ALLOW(fcntl),
#endif
#ifdef __NR_getcpu
        ALLOW(getcpu),
#endif
#ifdef __NR_membarrier
        ALLOW(membarrier),
#endif
        BPF_STMT(BPF_RET|BPF_K,SECCOMP_RET_ERRNO|EPERM)
    };
    const struct sock_fprog program={(unsigned short)(sizeof rules/sizeof rules[0]),rules};
    return prctl(PR_SET_NO_NEW_PRIVS,1,0,0,0)||prctl(PR_SET_SECCOMP,SECCOMP_MODE_FILTER,&program);
}
#undef ALLOW

int main(void) {
    if(limits())return 4;
#ifdef __GLIBC__
    /* Modern codecs may create several workers. glibc's default per-thread
     * malloc arenas reserve large virtual address ranges, starving the worker
     * pool under RLIMIT_AS even for small images. Bound arenas, not the
     * existing process memory, CPU or wall limits. */
    if(!mallopt(M_ARENA_MAX,2))return 4;
#endif
    alarm(25);
#if LIBHEIF_HAVE_VERSION(1,17,0)
    if(heif_init(NULL).code)return 4;
#endif
    if(isolate())return 4;
    uint8_t *source=malloc(MAX_INPUT+1);
    if(!source)return 4;
    size_t n=fread(source,1,MAX_INPUT+1,stdin);
    int result=1,mime=0;
    struct heif_context *context=NULL;
    struct heif_image_handle *handle=NULL;
    struct heif_image *decoded=NULL,*scaled=NULL;
    struct heif_decoding_options *options=NULL;
    if(ferror(stdin)||n<16||n>MAX_INPUT)goto done;
    const char *type=heif_get_file_mime_type(source,(int)n);
    if(!type)goto done;
    if(!strcmp(type,"image/heic"))mime=1;
    else if(!strcmp(type,"image/heif"))mime=2;
    else goto done; /* No video, sequences, AVIF or disguised generic file types. */
    context=heif_context_alloc();
    if(!context)goto done;
    heif_context_set_maximum_image_size_limit(context,10000);
#if LIBHEIF_HAVE_VERSION(1,17,0)
    heif_context_set_max_decoding_threads(context,0);
#endif
    if(heif_context_read_from_memory_without_copy(context,source,n,NULL).code)goto done;
    if(heif_context_get_primary_image_handle(context,&handle).code)goto done;
    int w=heif_image_handle_get_width(handle),h=heif_image_handle_get_height(handle);
    int raw_w=heif_image_handle_get_ispe_width(handle),raw_h=heif_image_handle_get_ispe_height(handle);
    if(!dimensions(w,h)||!dimensions(raw_w,raw_h)){result=2;goto done;}
    options=heif_decoding_options_alloc();
    if(!options)goto done;
    options->convert_hdr_to_8bit=1;
    if(heif_decode_image(handle,&decoded,heif_colorspace_RGB,heif_chroma_interleaved_RGB,options).code)goto done;
    if(heif_image_get_primary_width(decoded)!=w||heif_image_get_primary_height(decoded)!=h)goto done;
    struct heif_image *preview=decoded;
    int longest=w>h?w:h;
    if(longest>MAX_PREVIEW){
        w=(w*MAX_PREVIEW+longest/2)/longest;
        h=(h*MAX_PREVIEW+longest/2)/longest;
        if(w<1)w=1;
        if(h<1)h=1;
        if(heif_image_scale_image(decoded,&scaled,w,h,NULL).code)goto done;
        preview=scaled;
    }
    int stride=0;
    const uint8_t *pixels=heif_image_get_plane_readonly(preview,heif_channel_interleaved,&stride);
    if(!pixels||w<1||h<1||w>MAX_PREVIEW||h>MAX_PREVIEW||stride<w*3||
        heif_image_get_width(preview,heif_channel_interleaved)!=w||
        heif_image_get_height(preview,heif_channel_interleaved)!=h||
        heif_image_get_bits_per_pixel(preview,heif_channel_interleaved)!=24)goto done;
    if(fwrite("JZHF",1,4,stdout)!=4||!write_u32((uint32_t)mime)||!write_u32((uint32_t)w)||!write_u32((uint32_t)h))goto done;
    for(int y=0;y<h;y++)if(fwrite(pixels+(size_t)y*(size_t)stride,1,(size_t)w*3,stdout)!=(size_t)w*3)goto done;
    if(fflush(stdout))goto done;
    result=0;
done:
    if(scaled)heif_image_release(scaled);
    if(decoded)heif_image_release(decoded);
    if(options)heif_decoding_options_free(options);
    if(handle)heif_image_handle_release(handle);
    if(context)heif_context_free(context);
    free(source);
    return result;
}

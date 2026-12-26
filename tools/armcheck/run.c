#include <stdio.h>
#include <stdlib.h>
#include <time.h>
#include "onnxruntime_c_api.h"
#define N (320*320)
static const OrtApi* a;
#define C(x) do{OrtStatus* st_=(x); if(st_){printf("error %s\n",a->GetErrorMessage(st_)); return 2;}}while(0)
int main(int c,char**v){ const OrtApiBase* b=OrtGetApiBase(); a=b->GetApi(ORT_API_VERSION); printf("ORT %s\n",b->GetVersionString()); fflush(stdout);
 OrtEnv*e; C(a->CreateEnv(3,"t",&e)); OrtSessionOptions*o; C(a->CreateSessionOptions(&o)); C(a->SetIntraOpNumThreads(o,1)); if(c>4) C(a->AddSessionConfigEntry(o,v[4],"1"));
 OrtSession*s; C(a->CreateSession(e,v[1],o,&s)); printf("session made\n"); fflush(stdout);
 float*x=malloc(3*N*4); FILE*f=fopen(v[2],"rb"); fread(x,4,3*N,f); fclose(f); OrtMemoryInfo*m; C(a->CreateCpuMemoryInfo(OrtArenaAllocator,OrtMemTypeDefault,&m)); int64_t d[]={1,3,320,320}; OrtValue*i; C(a->CreateTensorWithDataAsOrtValue(m,x,3*N*4,d,4,ONNX_TENSOR_ELEMENT_DATA_TYPE_FLOAT,&i));
 const char*in[]={"photo"},*on[]={"page"}; OrtValue*r=0; C(a->Run(s,0,in,(const OrtValue*const*)&i,1,on,1,&r)); float*y; C(a->GetTensorMutableData(r,(void**)&y)); f=fopen(v[3],"wb"); fwrite(y,4,N,f); fclose(f); printf("run done\n"); return 0; }

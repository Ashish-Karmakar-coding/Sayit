#include "llama.h"
#include <chrono>
#include <iostream>
#include <memory>
#include <string>
#include <vector>
#include <sys/resource.h>
#include <stdexcept>
using namespace std;

static const char *systemPrompt = R"(<|im_start|>system
Map one English voice request to a JSON array [tool,target,value]. Copy exact words, omit instruction words. Use "" for unused fields. Tools:
note: value is dictated text
task: value is new task text
complete: target is finished task
reopen: target is task to mark unfinished
reschedule: target is task, value is new spoken time
folder: value is new folder name
rename_folder: target old folder, value new name
append: target note title, value text to add
search: value is query
clarify: unrelated, ambiguous, destructive, negated, or multiple commands.
Important: never act on negations or deletes. If unsure use clarify. A list item is a task. Use search only for saved data.
Examples:
Don't mark homework done -> ["clarify","",""]
Erase all photos -> ["clarify","",""]
Create a task and a folder -> ["clarify","",""]
What is the temperature -> ["clarify","",""]
Make this different -> ["clarify","",""]
Check off homework -> ["complete","homework",""]
Return homework to pending -> ["reopen","homework",""]
Put get pizza on my list -> ["task","","get pizza"]
Find notes about music -> ["search","","music"]
I've finished buy milk -> ["complete","buy milk",""]
Make a directory called Trips -> ["folder","","Trips"]
Move the reminder for call Dad to Friday at noon -> ["reschedule","call Dad","Friday at noon"]
Note that the door is blue -> ["note","","the door is blue"]
<|im_end|>
<|im_start|>user
)";
static const char *grammar = R"GRAM(root ::= "[" (single | target | pair | reject) "]"
single ::= "\"" ("note" | "task" | "folder" | "search") "\",\"\"," field
target ::= "\"" ("complete" | "reopen") "\"," field ",\"\""
pair ::= "\"" ("reschedule" | "append" | "rename_folder") "\"," field "," field
reject ::= "\"clarify\",\"\",\"\""
field ::= "\"" [^"\\\x00-\x1F]* "\""
)GRAM";

struct Planner {
    unique_ptr<llama_model, decltype(&llama_model_free)> model{nullptr, llama_model_free};
    unique_ptr<llama_context, decltype(&llama_free)> ctx{nullptr, llama_free};
    const llama_vocab *vocab;
    int prefixSize = 0;
    vector<llama_token> tokens(const string &s, bool special) {
        vector<llama_token> v(s.size()+16);
        int n=llama_tokenize(vocab,s.data(),s.size(),v.data(),v.size(),false,special);
        if(n<0) throw runtime_error("tokenize");
        v.resize(n);
        return v;
    }
    void feed(vector<llama_token> &v) {
        if(llama_decode(ctx.get(),llama_batch_get_one(v.data(),v.size()))) throw runtime_error("decode");
    }
    Planner(const char *path,int threads) {
        auto mp=llama_model_default_params();
        mp.n_gpu_layers=0;
        model.reset(llama_model_load_from_file(path,mp));
        if(!model) throw runtime_error("load");
        vocab=llama_model_get_vocab(model.get());
        auto cp=llama_context_default_params();
        cp.n_ctx=1024; cp.n_batch=512; cp.n_threads=cp.n_threads_batch=threads;
        ctx.reset(llama_init_from_model(model.get(),cp));
        if(!ctx) throw runtime_error("context");
        auto prefix=tokens(systemPrompt,true);
        prefixSize=prefix.size();
        // Persist only the fixed system instructions, before any user tokens are fed.
        // Private app storage, one pinned model and one pinned llama.cpp revision.
        string cache=string(path)+".b6500.prefix";
        vector<llama_token> cached(prefix.size());
        size_t count=0;
        if (llama_state_seq_load_file(ctx.get(), cache.c_str(), 0, cached.data(), cached.size(), &count)
                && count==prefix.size() && cached==prefix) return;
        llama_memory_clear(llama_get_memory(ctx.get()),true);
        feed(prefix);
        string tmp=cache+".tmp";
        if (llama_state_seq_save_file(ctx.get(),tmp.c_str(),0,prefix.data(),prefix.size()))
            rename(tmp.c_str(),cache.c_str());
    }
    string plan(const string &input) {
        if(!llama_memory_seq_rm(llama_get_memory(ctx.get()),0,prefixSize,-1)) throw runtime_error("reset");
        auto v=tokens(input,false);
        auto end=tokens("<|im_end|>\n<|im_start|>assistant\n<think>\n\n</think>\n\n",true);
        v.insert(v.end(),end.begin(),end.end());
        if(v.size()>384) return "";
        feed(v);
        unique_ptr<llama_sampler,decltype(&llama_sampler_free)> sampler(
            llama_sampler_chain_init(llama_sampler_chain_default_params()),llama_sampler_free);
        auto g=llama_sampler_init_grammar(vocab,grammar,"root");
        if(!g) throw runtime_error("grammar");
        llama_sampler_chain_add(sampler.get(),g);
        llama_sampler_chain_add(sampler.get(),llama_sampler_init_greedy());
        string result;
        for(int i=0;i<64;i++){
            auto id=llama_sampler_sample(sampler.get(),ctx.get(),-1);
            if(llama_vocab_is_eog(vocab,id)) break;
            char buf[512];
            int n=llama_token_to_piece(vocab,id,buf,sizeof(buf),0,false);
            if(n<=0) return "";
            result.append(buf,n);
            if(result.size()>=2 && result.compare(result.size()-2,2,"\"]")==0) break;
            if(llama_decode(ctx.get(),llama_batch_get_one(&id,1))) throw runtime_error("generate");
        }
        return result;
    }
};
#ifdef SAYIT_BENCH
static long ms() {
    return chrono::duration_cast<chrono::milliseconds>(chrono::steady_clock::now().time_since_epoch()).count();
}
int main(int argc,char **argv){
    if(argc!=3) return 2;
    llama_backend_init();
    auto start=ms();
    Planner p(argv[1],stoi(argv[2]));
    cout<<"load\t"<<ms()-start<<endl;
    string line;
    while(getline(cin,line)){
        start=ms();
        auto response=p.plan(line);
        rusage u{};
        getrusage(RUSAGE_SELF,&u);
        cout<<ms()-start<<"\t"<<u.ru_maxrss<<"\t"<<response<<endl;
    }
}
#endif

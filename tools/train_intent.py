"""Train two small English classifiers. Run with Python, numpy and scikit-learn.
The training examples are synthetic, with no personal notes or recordings.
"""
from pathlib import Path
import random
import re
from sklearn.feature_extraction import DictVectorizer
from sklearn.linear_model import LogisticRegression

rng = random.Random(42)
root = Path(__file__).resolve().parents[1] / "app/src/main/resources"
root.mkdir(exist_ok=True, parents=True)
starts = ["", "", "", "hey", "please", "can you", "could you please", "would you",
          "i want to", "i'd like to", "i need you to", "let's", "just", "quickly", "will you"]
notes = ["note to self", "make a note of this", "note", "note that", "jot down", "jot this down", "write down", "write this down",
         "remember that", "remember this", "remember", "save this thought", "record this idea",
         "make a memo", "keep a record of", "save this as a note", "put this in my notes",
         "add to my notes", "take down", "put this down", "log this", "capture an idea",
         "and note", "at a note", "taken note", "leave myself a note", "keep this in mind"]
tasks = ["remind me to", "remind me", "i need to", "i have to", "don't let me forget to",
         "don't forget to", "put this on my agenda", "create a reminder", "task", "to do",
         "to do list", "the task", "new task", "added task", "at a task", "this to my to do list",
         "put this on my list", "make this a task", "set a reminder to", "add an item", "list"]
for verb in "take add make create record write save jot keep log draft start capture store type".split():
    for noun in ["a note", "notes", "a new note", "a quick note", "a note that", "a memo"]:
        notes.append(verb+" "+noun)
for verb in "add write make create save start build prepare draft put set record".split():
    for noun in ["a task", "a new task", "a list", "a to do", "a to do list", "a todo list",
                 "a task list", "a checklist", "a shopping list", "a grocery list", "a reminder"]:
        tasks.append(verb+" "+noun)
for dest in ["my list", "my to do list", "my todo list", "the list", "the task list", "my tasks"]:
    for v in ["add to", "add this to", "put it on", "put on", "add this on"]:
        tasks.append(v+" "+dest)
shots = [verb+" "+noun for verb in ["take", "save", "add", "attach", "grab", "include", "capture"]
         for noun in ["a screenshot", "a screen shot", "this screenshot", "a screenshot of this",
                      "a screenshot of the screen", "a snapshot of this screen"]]
shots += ["save this screen as a note", "take a screenshot of this video", "make a note of this screen", "screenshot this", "screenshot", "screen shot", "capture my screen", "capture the screen",
          "capture this screen", "save what's on screen", "make a note with a screenshot",
          "take a note and attach a screenshot", "write a note with this screenshot", "snap this screen"]
tails = ["", "", "and add it to my notes", "and add it to that note with a text",
         "and make a note", "and attach it to a note", "and write", "with the text",
         "with a note", "and note", "and write down", "with the caption", "with text",
         "and add a note", "and add it to a note", "and add it to my note with text"]
other = ["", "hello there", "unrelated", "what is the weather", "and", "call my brother",
         "write", "please", "take a", "add", "send a message", "tell me a story", "play music",
         "a bank note", "what is a note", "show my tasks", "delete a note", "open my list",
         "what is on my to do list", "how do i take a screenshot", "do not take a screenshot",
         "delete my notes", "this is a screenshot", "tell me about my task", "what is this",
         "where is the screenshot", "find my notes", "stop writing", "what time is it", "read my notes"]
bodies = ["call my brother", "buy tea", "milk eggs bread", "the meeting starts at eight",
          "my train leaves tomorrow", "this is a great idea", "visit this place", "review later",
          "a new project", "follow up with sam", "this recipe is delicious", "the task is done",
          "buy a new screen", "take a break", "email the list", "watch this later", "send a screenshot",
          "about a trip", "to call dad", "to buy milk", "i loved this part", "add a table", "a note about the project", "my favorite scene",
          "this", "today", "pay rent", "the blue one", "try it", "check the notes", "an example"]

def tokens(text):
    return re.findall("[a-z0-9']+", text)

def intent(ws):
    feats = {"w:"+w for w in ws}
    feats.update("b:"+a+"_"+b for a,b in zip(ws,ws[1:]))
    feats.update(str(i)+":"+w for i,w in enumerate(ws[:3]))
    return dict.fromkeys(feats,1)

def boundary(ws,i):
    # At each gap estimate whether the dictated content begins here.
    at = lambda j: ws[j] if 0 <= j < len(ws) else "#"
    feats = [str(j)+":"+at(i+j) for j in range(-3,2)]
    feats += ["prev:"+at(i-2)+"_"+at(i-1), "pair:"+at(i-1)+"_"+at(i)]
    return {key:1 for key in feats if "unknown" not in key}

x,y,gaps,labels = [],[],[],[]
for label,phrases,count in [(0,other,2200),(1,notes,2800),(2,tasks,3200),(3,shots,3000)]:
    for _ in range(count):
        phrase = rng.choice(phrases)
        if label==3 and rng.random()<.72:
            phrase += " "+rng.choice(tails)
        prefix = tokens(rng.choice(starts)+" "+phrase)
        body = tokens(rng.choice(bodies)) if label and rng.random()<.54 else []
        if body and rng.random() < .32:
            body = [rng.choice(["about", "to", "the", "this", "unknown"]), "unknown", "unknown"]
        if label and not body and rng.random()<.12:
            prefix.extend(tokens(rng.choice(["please","for me"])))
        ws = prefix+body
        x.append(intent(ws))
        y.append(label)
        if label:
            for i in range(1,len(ws)+1):
                gaps.append(boundary(ws,i))
                labels.append(int(i==len(prefix)))

# Contrast requests to capture with mentions of screenshots inside a note or task.
for _ in range(360):
    label = rng.choice([1,2])
    prefix = tokens(rng.choice(starts)+" "+rng.choice(["remind me to","add a task","create a reminder","i need to"] if label==2 else ["note that","jot down","write down","remember that"]))
    ws = prefix+tokens(rng.choice(["take a screenshot","send a screenshot","save a screenshot","attach a screenshot later"]))
    x.append(intent(ws))
    y.append(label)
    for i in range(1,len(ws)+1):
        gaps.append(boundary(ws,i))
        labels.append(int(i==len(prefix)))

def fit(name,rows,targets):
    vec = DictVectorizer()
    model = LogisticRegression(C=4, max_iter=400, tol=1e-6).fit(vec.fit_transform(rows),targets)
    with (root/(name+".tsv")).open("w",encoding="ascii",newline="\n") as f:
        for key,values in zip(["bias",*vec.get_feature_names_out()],[model.intercept_,*model.coef_.T]):
            f.write(str(key)+"\t"+"\t".join("%.6f"%v for v in values)+"\n")
    print(name,len(rows),len(vec.vocabulary_))
fit("intent",x,y)
fit("boundary",gaps,labels)

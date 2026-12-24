"""Build a compact offline TF-IDF classifier using synthetic vocabulary only."""
from pathlib import Path
from itertools import combinations
from sklearn.feature_extraction.text import TfidfVectorizer
from sklearn.linear_model import LogisticRegression

topics = {
    "Work": "client meeting project proposal office report deadline manager team presentation sprint interview contract email colleague conference standup",
    "Study": "study lecture homework notes revision textbook class exam assignment tutorial python mathematics programming lesson university course chapter school",
    "Personal": "family birthday anniversary brother sister mom dad parents home laundry friend wedding chores grandma cousin",
    "Shopping": "buy groceries shopping grocery milk apples vegetables bread eggs coffee tea cheese bananas fruit supermarket butter",
    "Finance": "money payment rent invoice bank budget taxes bills bill expenses salary pay investment credit insurance loan savings",
    "Health": "health workout exercise medicine prescription gym doctor jogging hospital dentist appointment yoga fitness medication vitamins run",
    "Ideas": "idea brainstorm concept invent prototype inspiration startup design sketch innovation creative invention draft",
    "Travel": "travel flights flight train airport hotel trip vacation itinerary tickets passport booking journey luggage tour visa",
}

def train():
    rows, labels = [], []
    for name, words in topics.items():
        for a, b in combinations(words.split(), 2):
            rows.append(f"{a} {b}")
            labels.append(name)
    vec = TfidfVectorizer()
    model = LogisticRegression(C=5, max_iter=500).fit(vec.fit_transform(rows), labels)
    path = Path(__file__).resolve().parents[1] / "app/src/main/resources/categories.tsv"
    with path.open("w", encoding="utf-8", newline="\n") as out:
        print(*model.classes_, sep="\t", file=out)
        print(*model.intercept_, sep="\t", file=out)
        for word, idx in sorted(vec.vocabulary_.items()):
            print(word, vec.idf_[idx], *model.coef_[:, idx], sep="\t", file=out)

if __name__ == "__main__":
    train()


yesdocumentprocess，donelargedocumentconvertandtool。


Pandoc yesmostlargedocumentformatconverttool，supporttypeformat。

#### install Pandoc
```bash
# Ubuntu/Termux
apt install pandoc

# verifyinstall
pandoc --version
```

```bash
pandoc input.md -o output.pdf --pdf-engine=xelatex -V CJKmainfont="Noto Sans CJK SC"

# Markdown → Word
pandoc input.md -o output.docx

# Markdown → HTML
pandoc input.md -o output.html --standalone

# Word → Markdown
pandoc input.docx -o output.md

# HTML → PDF
pandoc input.html -o output.pdf --pdf-engine=xelatex

for f in *.md; do pandoc "$f" -o "${f%.md}.pdf" --pdf-engine=xelatex; done
```

XeLaTeX yessupport Unicode andnow LaTeX ，finishsupportChinese。

#### install TeX Live（including XeLaTeX）
```bash
apt install texlive-xetex texlive-fonts-recommended

apt install texlive-full
```

```bash
xelatex document.tex

xelatex document.tex && xelatex document.tex
```

```bash
# usingcustomtemplate
pandoc input.md -o output.pdf --template=mytemplate.tex --pdf-engine=xelatex

# adddirectory
pandoc input.md -o output.pdf --toc --pdf-engine=xelatex

pandoc input.md -o output.pdf --pdf-engine=xelatex \
  -V geometry:margin=2cm \
  -V CJKmainfont="Noto Sans CJK SC" \
  -V fontsize=12pt
```


### 📊 textprocesstool
```bash
apt install wkhtmltopdf
wkhtmltopdf input.html output.pdf

# LibreOffice - Office documentprocess
apt install libreoffice
libreoffice --headless --convert-to pdf document.docx

# csvkit - CSV dataprocess
pip install csvkit
csvcut -c 1,3 data.csv > output.csv
csvsql --query "SELECT * FROM data WHERE value > 100" data.csv
```

```bash
grep -r "offkey" .

rg "offkey" --type md

rename 's/old/new/' *.txt

pdftotext document.pdf output.txt
```

```bash
npm install -g markdown-toc
markdown-toc -i README.md

# prettier - format Markdown
npm install -g prettier
prettier --write *.md
```


```bash
vim report.md

pandoc report.md -o report.pdf \
  --pdf-engine=xelatex \
  --toc \
  -V CJKmainfont="Noto Sans CJK SC" \
  -V geometry:margin=2.5cm
```

```bash
pandoc document.md -o document.pdf --pdf-engine=xelatex
pandoc document.md -o document.docx
pandoc document.md -o document.html --standalone
```

```bash
cat > paper.tex << 'EOF'
\documentclass{article}
\usepackage{xeCJK}
\setCJKmainfont{Noto Sans CJK SC}
\title{I}
\author{}
\begin{document}
\maketitle
\section{}
correctcontent...
\end{document}
EOF

# compile
xelatex paper.tex
```


```
workspace/
├── source/ # file（Markdown, LaTeX）
├── output/         # outputfile（PDF, DOCX）
├── templates/      # customtemplate
├── images/ # image
└── README.md
```


```bash
apt install fonts-noto-cjk

-V CJKmainfont="Noto Sans CJK SC"
```

create YAML data：
```yaml
---
title: "documenttitle"
author: ""
date: 2025-11-29
geometry: margin=2cm
fontsize: 12pt
---
```

```bash
for file in source/*.md; do
    filename=$(basename "$file" .md)
    pandoc "$file" -o "output/${filename}.pdf" --pdf-engine=xelatex
done
```


- 💡 using Pandoc + XeLaTeX ，donehigh PDF
- 💡 Markdown yesmostfileformat，easyedit、easyversion
- 💡 using Git documentversion（alreadyconfiguration .gitignore）
- 💡 complexcomplexneedcan LaTeX
- 💡 processsuggestedusing Shell scriptauto

Happy Writing! �✨

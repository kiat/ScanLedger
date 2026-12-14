# Builds docs/report.pdf from report.tex with pdflatex (run twice for the table of contents).
TEX = report

.PHONY: all pdf clean distclean

all: pdf

pdf:
	pdflatex -interaction=nonstopmode -halt-on-error $(TEX).tex
	pdflatex -interaction=nonstopmode -halt-on-error $(TEX).tex

# Remove LaTeX temporary files, keep the PDF.
clean:
	rm -f $(TEX).aux $(TEX).log $(TEX).toc $(TEX).out $(TEX).fls $(TEX).fdb_latexmk $(TEX).synctex.gz $(TEX).lof $(TEX).lot

# Remove temporary files and the PDF.
distclean: clean
	rm -f $(TEX).pdf

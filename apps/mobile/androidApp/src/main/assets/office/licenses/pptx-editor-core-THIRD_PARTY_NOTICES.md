# Third-party notices for @pptx-editor.dev/core

## Material Symbols

`src/editor/icon-paths.ts` holds SVG path data from Material Symbols by Google, licensed under the Apache License, Version 2.0 (https://github.com/google/material-design-icons). The license text is in this package's `LICENSE` file.

## ECMA-376 preset geometries

The preset geometry and text warp tables, which this package inlines from `@eigenpal/ooxml-core` (`drawingml-preset-geometry.generated.ts` and `drawingml-preset-text-warp.generated.ts`) at build time, are generated from `presetShapeDefinitions.xml` and `presetTextWarpDefinitions.xml` in ECMA-376 Part 1, 5th edition (2016), published by Ecma International (https://ecma-international.org/publications-and-standards/standards/ecma-376/). They are used under the Ecma copyright notice below.

```
COPYRIGHT NOTICE

© Ecma International

By obtaining and/or copying this work, you (the licensee) agree that you have read, understood, and will comply with the following terms and conditions.

This document may be copied, published and distributed to others, and certain derivative works of it may be prepared, copied, published, and distributed, in whole or in part, provided that the above copyright notice and this Copyright License and Disclaimer are included on all such copies and derivative works. The only derivative works that are permissible under this Copyright License and Disclaimer are:

(i) works which incorporate all or portion of this document for the purpose of providing commentary or explanation (such as an annotated version of the document),

(ii) works which incorporate all or portion of this document for the purpose of incorporating features that provide accessibility,

(iii) translations of this document into languages other than English and into different formats and

(iv) works by making use of this specification in standard conformant products by implementing (e.g. by copy and paste wholly or partly) the functionality therein.

However, the content of this document itself may not be modified in any way, including by removing the copyright notice or references to Ecma International, except as required to translate it into languages other than English or into a different format.

The official version of an Ecma International document is the English language version on the Ecma International website. In the event of discrepancies between a translated version and the official version, the official version shall govern.

The limited permissions granted above are perpetual and will not be revoked by Ecma International or its successors or assigns.

This document and the information contained herein is provided on an "AS IS" basis and ECMA INTERNATIONAL DISCLAIMS ALL WARRANTIES, EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO ANY WARRANTY THAT THE USE OF THE INFORMATION HEREIN WILL NOT INFRINGE ANY OWNERSHIP RIGHTS OR ANY IMPLIED WARRANTIES OF MERCHANTABILITY OR FITNESS FOR A PARTICULAR PURPOSE.
```

## HarfBuzz

`dist/harfbuzz.wasm` contains HarfBuzz, distributed by `harfbuzzjs` (its license is below). The component versions, source URLs, and notice checksums are in `licenses/harfbuzz-manifest.json`. The following files contain the component copyright and permission notices. The source and runtime notices also cover optional upstream components.

- HarfBuzz source copyright and permission notices: `licenses/HarfBuzz-source-notices.txt`
- HarfBuzz primary license: `licenses/HarfBuzz-COPYING.txt`
- Microsoft USE shaping data: `licenses/HarfBuzz-Microsoft-MIT.txt`
- Emscripten JavaScript runtime: `licenses/Emscripten-LICENSE.txt`
- Emscripten bundled C library: `licenses/musl-COPYRIGHT.txt`
- Emscripten bundled compiler runtime: `licenses/compiler-rt-LICENSE.txt`
- Unicode data tables: `licenses/Unicode-LICENSE.txt`

## MicroType Express

`src/store/fonts/` decodes embedded fonts in the MicroType Express (MTX) format described in the W3C Member Submission "MicroType Express (MTX) Font Format" (2008), https://www.w3.org/Submission/MTX/. Monotype Imaging grants a royalty-free license to implement the format, and a patent license, in its MTX licensing statement sent on 5 June 2014 (https://www.w3.org/standards/licensing/). The statement covers the format as of 28 December 2011. The decoder is an independent implementation; it contains no Monotype code.

## harfbuzzjs

```
Copyright (c) 2019-2026 The harfbuzzjs project authors

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.
```


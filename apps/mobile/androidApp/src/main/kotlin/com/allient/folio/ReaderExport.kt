package com.allient.folio

import android.content.Context
import com.allient.folio.reader.*
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.graphics.color.PDColor
import com.tom_roush.pdfbox.pdmodel.graphics.color.PDDeviceRGB
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.*
import org.json.JSONObject
import java.io.File

/** Export adds editable standard annotations to the original, preserving its text and vectors. */
internal object ReaderExport {
    /** Draws an ink annotation's appearance: a round-capped polyline in the pen colour, inside the box of the annotation. */
    private fun drawInk(document: PDDocument, annotation: PDAnnotationMarkup, ink: FloatArray, width: Float, color: PDColor, opacity: Float, highlighter: Boolean) {
        val stream = PDAppearanceStream(document)
        stream.bBox = annotation.rectangle
        stream.resources = com.tom_roush.pdfbox.pdmodel.PDResources()
        com.tom_roush.pdfbox.pdmodel.PDPageContentStream(document, stream).use { out ->
            // A highlighter tints the page as on the screen: opaque, it hid the words under it.
            if (highlighter || opacity < 1f) out.setGraphicsStateParameters(com.tom_roush.pdfbox.pdmodel.graphics.state.PDExtendedGraphicsState().apply {
                strokingAlphaConstant = opacity
                if (highlighter) blendMode = com.tom_roush.pdfbox.pdmodel.graphics.blend.BlendMode.MULTIPLY
            })
            out.setStrokingColor(color)
            out.setLineWidth(width)
            out.setLineCapStyle(1)
            out.setLineJoinStyle(1)
            out.moveTo(ink[0], ink[1])
            if (ink.size == 2) out.lineTo(ink[0], ink[1]) // a dot
            for (i in 1 until ink.size / 2) out.lineTo(ink[i * 2], ink[i * 2 + 1])
            out.stroke()
        }
        annotation.appearance = PDAppearanceDictionary().apply { setNormalAppearance(stream) }
    }

    /** How far, in PDF points (1/72 inch), a stroke point may sit from its simplified line: far below what an eye or a printer can tell apart. */
    private const val INK_TOLERANCE = 0.25f

    /**
     * Puts the pages in the person's order. What a page takes from the nodes above it (size, rotation, fonts) is written on
     * the page itself first, because all of them then lie under one node. A PDF that may not be put together anew stays as it is.
     */
    private fun reorder(document: PDDocument, order: ReadingOrder) {
        if (!order.changed || !document.currentAccessPermission.canAssembleDocument()) return
        val pages = document.pages.toList()
        pages.forEach { page -> page.resources?.let { page.resources = it }; page.mediaBox = page.mediaBox; page.cropBox = page.cropBox; page.rotation = page.rotation }
        val root = document.pages.cosObject; val kids = com.tom_roush.pdfbox.cos.COSArray()
        repeat(order.count) { place -> val page = pages[order.at(place)].cosObject; page.setItem(com.tom_roush.pdfbox.cos.COSName.PARENT, root); kids.add(page) }
        root.setItem(com.tom_roush.pdfbox.cos.COSName.KIDS, kids); root.setInt(com.tom_roush.pdfbox.cos.COSName.COUNT, order.count)
        // Labels (i, ii, 1, 2…) go by place, so they would name other pages now.
        document.documentCatalog.cosObject.removeItem(com.tom_roush.pdfbox.cos.COSName.getPDFName("PageLabels"))
    }

    fun annotatedPdf(context: Context, original: ReaderDocument, annotations: List<ReaderAnnotation>, output: File): File {
        PDFBoxResourceLoader.init(context.applicationContext)
        try {
            val loaded = try { PDDocument.load(File(original.path), MemoryUsageSetting.setupMixed(24L * 1024 * 1024)) }
                catch (locked: com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException) { throw UserInputException(R.string.error_export_pdf_password, "This PDF is password protected, so it can't be exported with annotations. Export your reading notes instead.", cause = locked) }
            loaded.use { document ->
                requireUser(annotations.all { it.kind == AnnotationKind.BOOKMARK } || document.currentAccessPermission.canModifyAnnotations(), R.string.error_export_pdf_no_annotations) { "This PDF does not permit annotations." }
                annotations.filter { it.kind != AnnotationKind.BOOKMARK }.forEach { a ->
                    val anchor = JSONObject(a.anchor); val index = anchor.getInt("page")
                    require(index in 0 until document.numberOfPages) { "Invalid annotation page" }
                    val page = document.getPage(index)
                    var inkStroke:FloatArray?=null;var inkWidth=0f
                    // A PDF has no mark that hides or recolours its words, and a dark highlight would make them unreadable: those are written as a pale one.
                    val color = if (a.markStyle == MarkStyle.Inverse || a.markStyle == MarkStyle.Cover) androidx.core.graphics.ColorUtils.blendARGB(a.color, 0xFFFFFFFF.toInt(), .7f) else a.color
                    val rgb = PDColor(floatArrayOf((color shr 16 and 255)/255f,(color shr 8 and 255)/255f,(color and 255)/255f),PDDeviceRGB.INSTANCE)
                    val annotation: PDAnnotation = when(a.kind) {
                        AnnotationKind.HIGHLIGHT, AnnotationKind.UNDERLINE -> {
                            val boxes=anchor.optJSONArray("rects") ?: return@forEach
                            val quads=mutableListOf<Float>();var left=Float.MAX_VALUE;var bottom=Float.MAX_VALUE;var right=-Float.MAX_VALUE;var top=-Float.MAX_VALUE
                            for(i in 0 until boxes.length()) {
                                val r=boxes.getJSONArray(i)
                                val x1=minOf(r.getDouble(0),r.getDouble(2)).toFloat();val x2=maxOf(r.getDouble(0),r.getDouble(2)).toFloat()
                                val y1=minOf(r.getDouble(1),r.getDouble(3)).toFloat();val y2=maxOf(r.getDouble(1),r.getDouble(3)).toFloat()
                                left=minOf(left,x1);right=maxOf(right,x2);bottom=minOf(bottom,y1);top=maxOf(top,y2)
                                quads.addAll(listOf(x1,y2,x2,y2,x1,y1,x2,y1))
                            }
                            if(quads.isEmpty())return@forEach
                            PDAnnotationTextMarkup(if(a.kind==AnnotationKind.UNDERLINE)(if(anchor.optString("underlineStyle") == "wavy") PDAnnotationTextMarkup.SUB_TYPE_SQUIGGLY else PDAnnotationTextMarkup.SUB_TYPE_UNDERLINE) else PDAnnotationTextMarkup.SUB_TYPE_HIGHLIGHT).apply {
                                if (a.kind == AnnotationKind.UNDERLINE && anchor.optString("underlineStyle") == "dashed") {
                                    borderStyle = PDBorderStyleDictionary().apply { width = 1.5f; style = PDBorderStyleDictionary.STYLE_DASHED; setDashStyle(com.tom_roush.pdfbox.cos.COSArray().apply { add(com.tom_roush.pdfbox.cos.COSFloat(5f)); add(com.tom_roush.pdfbox.cos.COSFloat(3f)) }) }
                                }
                                quadPoints=quads.toFloatArray();rectangle=PDRectangle(left,bottom,right-left,top-bottom)
                            }
                        }
                        AnnotationKind.INK -> {
                            val points=anchor.getJSONArray("points");val raw=FloatArray(points.length()*2)
                            for(i in 0 until points.length()){val p=points.getJSONArray(i);raw[i*2]=p.getDouble(0).toFloat();raw[i*2+1]=p.getDouble(1).toFloat()}
                            // PDFBox keeps an object for every number, so a stroke is thinned to the points that shape it: the PDF looks the same and a book with a lot of ink exports without running out of memory.
                            val ink=simplifyInk(raw,INK_TOLERANCE)
                            var minX=Float.MAX_VALUE;var minY=Float.MAX_VALUE;var maxX=-Float.MAX_VALUE;var maxY=-Float.MAX_VALUE
                            for(i in 0 until ink.size/2){val x=ink[i*2];val y=ink[i*2+1];if(x<minX)minX=x;if(x>maxX)maxX=x;if(y<minY)minY=y;if(y>maxY)maxY=y}
                            val strokeWidth=anchor.optDouble("width",2.0).toFloat()
                            PDAnnotationMarkup().apply {
                                cosObject.setName(com.tom_roush.pdfbox.cos.COSName.SUBTYPE,"Ink")
                                inkList=arrayOf(ink)
                                rectangle=PDRectangle(minX-strokeWidth,minY-strokeWidth,maxX-minX+strokeWidth*2,maxY-minY+strokeWidth*2)
                                borderStyle=PDBorderStyleDictionary().apply { width=strokeWidth }
                                inkStroke=ink;inkWidth=strokeWidth
                            }
                        }
                        else -> PDAnnotationText().apply { rectangle=PDRectangle(page.cropBox.lowerLeftX+20,page.cropBox.upperRightY-44,24f,24f);name=PDAnnotationText.NAME_NOTE }
                    }
                    annotation.annotationName=a.id;annotation.color=rgb;annotation.contents=a.note.ifBlank { a.quote };annotation.setPrinted(true);annotation.page=page
                    if(annotation is PDAnnotationMarkup)annotation.titlePopup="Folio"
                    page.annotations.add(annotation)
                    // PDFBox gives every annotation it draws its own 400 KB buffer, so a few thousand strokes ran out of memory even when thinned:
                    // ink is drawn here into the document's shared one instead.
                    val stroke=inkStroke
                    if(stroke!=null&&annotation is PDAnnotationMarkup)drawInk(document,annotation,stroke,inkWidth,rgb,(a.color ushr 24)/255f,anchor.optString("brush")=="Highlighter") else annotation.constructAppearances()
                }
                reorder(document, ReadingOrder(document.numberOfPages, original.pageOrder))
                try { document.save(output) }
                catch (error: java.io.IOException) { if (document.isEncrypted) throw UserInputException(R.string.error_export_pdf_encrypted, "This PDF is encrypted, so it can't be exported with annotations. Export your reading notes instead.", cause = error) else throw error }
            }
            return output
        } catch(error:Throwable){output.delete();throw error}
    }
}

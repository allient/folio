import PhotosUI
import PDFKit
import UIKit
import UniformTypeIdentifiers
import Shared

/// Asks for a picture from the camera, the photo library or a PDF's first page, cuts it to the page's shape and keeps it.
final class TemplateAdder: NSObject, UIImagePickerControllerDelegate, UINavigationControllerDelegate, PHPickerViewControllerDelegate, UIDocumentPickerDelegate {
    let templates = IosTemplates()
    private var aspect: CGFloat = 0.625

    func add(from source: String, aspect: CGFloat) {
        self.aspect = aspect
        let picker: UIViewController
        if source == "pdf" {
            let documents = UIDocumentPickerViewController(forOpeningContentTypes: [.pdf], asCopy: true)
            documents.delegate = self
            picker = documents
        } else if source == "camera", UIImagePickerController.isSourceTypeAvailable(.camera) {
            let camera = UIImagePickerController()
            camera.sourceType = .camera
            camera.delegate = self
            picker = camera
        } else {
            var configuration = PHPickerConfiguration()
            configuration.filter = .images
            let photos = PHPickerViewController(configuration: configuration)
            photos.delegate = self
            picker = photos
        }
        // After the Compose sheet's own menu has closed.
        DispatchQueue.main.asyncAfter(deadline: .now() + 0.3) { topController()?.present(picker, animated: true) }
    }

    private func keep(_ image: UIImage) {
        guard image.size.width > 0, image.size.height > 0 else { return }
        let size = aspect > 1 ? CGSize(width: 1920, height: 1920 / aspect) : CGSize(width: 1920 * aspect, height: 1920)
        let format = UIGraphicsImageRendererFormat()
        format.scale = 1
        format.opaque = true
        let data = UIGraphicsImageRenderer(size: size, format: format).jpegData(withCompressionQuality: 0.85) { _ in
            let fill = max(size.width / image.size.width, size.height / image.size.height)
            let drawn = CGSize(width: image.size.width * fill, height: image.size.height * fill)
            image.draw(in: CGRect(x: (size.width - drawn.width) / 2, y: (size.height - drawn.height) / 2, width: drawn.width, height: drawn.height))
        }
        let file = URL(fileURLWithPath: NSTemporaryDirectory()).appendingPathComponent(UUID().uuidString + ".jpg")
        guard (try? data.write(to: file)) != nil else { return }
        templates.add(source: file.path, landscape: aspect > 1)
        try? FileManager.default.removeItem(at: file)
    }

    func imagePickerController(_ picker: UIImagePickerController, didFinishPickingMediaWithInfo info: [UIImagePickerController.InfoKey: Any]) {
        picker.dismiss(animated: true)
        if let image = info[.originalImage] as? UIImage { keep(image) }
    }

    func imagePickerControllerDidCancel(_ picker: UIImagePickerController) { picker.dismiss(animated: true) }

    func picker(_ picker: PHPickerViewController, didFinishPicking results: [PHPickerResult]) {
        picker.dismiss(animated: true)
        guard let item = results.first?.itemProvider, item.canLoadObject(ofClass: UIImage.self) else { return }
        item.loadObject(ofClass: UIImage.self) { [weak self] object, _ in
            guard let image = object as? UIImage else { return }
            DispatchQueue.main.async { self?.keep(image) }
        }
    }

    func documentPicker(_ controller: UIDocumentPickerViewController, didPickDocumentsAt urls: [URL]) {
        guard let url = urls.first, let page = PDFDocument(url: url)?.page(at: 0) else { return }
        keep(page.thumbnail(of: CGSize(width: 1920, height: 1920), for: .cropBox))
    }
}

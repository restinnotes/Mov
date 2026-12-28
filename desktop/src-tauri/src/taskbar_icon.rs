use image::{imageops::FilterType, ImageFormat};
use tauri::{image::Image, WebviewWindow};

// Tauri uses the first ICO entry (16 px) for the window. Windows 11's
// standard taskbar shows it at 24 logical pixels, magnifying the fine lines.
fn render(scale_factor: f64) -> image::ImageResult<Image<'static>> {
    let size = (24.0 * scale_factor).round() as u32;
    let source = image::load_from_memory_with_format(
        include_bytes!("../icons/128x128.png"),
        ImageFormat::Png,
    )?;
    let pixels = source
        .resize_exact(size, size, FilterType::Lanczos3)
        .into_rgba8();
    Ok(Image::new_owned(pixels.into_raw(), size, size))
}

pub fn apply(window: &WebviewWindow, scale_factor: f64) {
    match render(scale_factor) {
        Ok(icon) => {
            if let Err(error) = window.set_icon(icon) {
                log::warn!("Could not set Windows taskbar icon: {error}");
            }
        }
        Err(error) => log::warn!("Could not decode Windows taskbar icon: {error}"),
    }
}

#[cfg(test)]
mod tests {
    #[test]
    fn renders_at_physical_taskbar_size() {
        for (scale, size) in [(1.0, 24), (1.25, 30), (1.5, 36), (2.0, 48)] {
            let icon = super::render(scale).unwrap();
            assert_eq!((icon.width(), icon.height()), (size, size));
            assert_eq!(icon.rgba().len(), (size * size * 4) as usize);
        }
    }
}

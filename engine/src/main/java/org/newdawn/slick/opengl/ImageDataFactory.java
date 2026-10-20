package org.newdawn.slick.opengl;

/**
 * Creates the image decoder for a texture path. Platforms may install a {@link Provider} (Android
 * falls back to BitmapFactory for non-PNG files); the default decodes PNG only, which covers FTL's
 * assets.
 */
public final class ImageDataFactory {
    public interface Provider {
        LoadableImageData create(String path);
    }

    private static Provider provider = new Provider() {
        @Override
        public LoadableImageData create(String path) {
            return new PNGImageData();
        }
    };

    private ImageDataFactory() {
    }

    public static void setProvider(Provider newProvider) {
        provider = newProvider;
    }

    public static LoadableImageData getImageDataFor(String path) {
        return provider.create(path);
    }
}

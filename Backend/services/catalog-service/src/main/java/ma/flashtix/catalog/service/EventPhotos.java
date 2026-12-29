package ma.flashtix.catalog.service;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.Locale;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.MemoryCacheImageInputStream;
import ma.flashtix.catalog.domain.Event;
import ma.flashtix.catalog.domain.EventPhoto;
import ma.flashtix.catalog.domain.EventPhotoRepository;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

@Service
public class EventPhotos {

    private static final long MAX_BYTES = 5L * 1024 * 1024;
    private static final int MAX_PIXELS = 16_000_000;

    private final EventService events;
    private final EventPhotoRepository photos;

    public EventPhotos(EventService events, EventPhotoRepository photos) {
        this.events = events;
        this.photos = photos;
    }

    @Transactional(readOnly = true)
    public EventPhoto find(Long id, String userId, boolean admin) {
        events.visibleEvent(id, userId, admin);
        return photos.findById(id).orElseThrow(() ->
                new ResponseStatusException(HttpStatus.NOT_FOUND, "Photo introuvable"));
    }

    @Transactional
    public void save(Long id, String organizerId, MultipartFile file) throws IOException {
        Event event = events.editableDraft(organizerId, id);
        if (file.getSize() > MAX_BYTES) {
            throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE, "La photo doit faire au plus 5 Mo");
        }
        byte[] data = file.getBytes();
        String contentType = validateImage(data);
        EventPhoto photo = photos.findById(id).orElseGet(() -> new EventPhoto(event));
        photo.replace(data, contentType);
        photos.save(photo);
    }

    @Transactional
    public void remove(Long id, String organizerId) {
        events.editableDraft(organizerId, id);
        photos.deleteById(id);
    }

    private static String validateImage(byte[] data) {
        try (var input = new MemoryCacheImageInputStream(new ByteArrayInputStream(data))) {
            var readers = ImageIO.getImageReaders(input);
            if (readers.hasNext()) {
                ImageReader reader = readers.next();
                try {
                    String type = switch (reader.getFormatName().toLowerCase(Locale.ROOT)) {
                        case "jpeg" -> MediaType.IMAGE_JPEG_VALUE;
                        case "png" -> MediaType.IMAGE_PNG_VALUE;
                        default -> throw invalidImage();
                    };
                    reader.setInput(input);
                    if ((long) reader.getWidth(0) * reader.getHeight(0) > MAX_PIXELS) {
                        throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                                "La photo ne doit pas dépasser 16 mégapixels");
                    }
                    reader.read(0);
                    return type;
                } finally {
                    reader.dispose();
                }
            }
        } catch (IOException e) {
            throw invalidImage();
        }
        throw invalidImage();
    }

    private static ResponseStatusException invalidImage() {
        return new ResponseStatusException(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "Choisissez une image JPEG ou PNG valide");
    }
}

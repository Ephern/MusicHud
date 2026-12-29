package indi.etern.musichud.client.ui.render.interop.vk;

import icyllis.arc3d.vulkan.VulkanImageMutableState;
import org.junit.jupiter.api.Test;
import org.lwjgl.vulkan.VK10;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class VulkanImageBarrierTest {
    private final VulkanImageMutableState state = new VulkanImageMutableState(
            VK10.VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL, VK10.VK_QUEUE_FAMILY_IGNORED);

    @Test
    void cachedImageIsCheckedAgainAfterArc3dWrites() {
        List<Integer> submitted = new ArrayList<>();
        VulkanImageBarrier.prepareForRead(state, submitted::add);
        assertEquals(VK10.VK_IMAGE_LAYOUT_GENERAL, state.getImageLayout());
        VulkanImageBarrier.prepareForRead(state, submitted::add);
        state.setImageLayout(VK10.VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL);
        VulkanImageBarrier.prepareForRead(state, submitted::add);
        assertEquals(List.of(VK10.VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL,
                VK10.VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL), submitted);
        assertEquals(VK10.VK_IMAGE_LAYOUT_GENERAL, state.getImageLayout());
    }

    @Test
    void rejectedSubmissionDoesNotPublishNewLayout() {
        assertThrows(IllegalStateException.class, () -> VulkanImageBarrier.prepareForRead(state, layout -> {
            throw new IllegalStateException("submission failed");
        }));
        assertEquals(VK10.VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL, state.getImageLayout());
    }
}
